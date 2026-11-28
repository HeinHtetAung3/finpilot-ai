import { useState } from 'react';
import { Link, useParams } from 'react-router';

import { ErrorBlock, LoadingBlock, ReadOnlyNotice } from '../../components/Feedback';
import { StatusBadge } from '../../components/StatusBadge';
import { ApiError } from '../../lib/apiClient';
import { formatMoney } from '../../lib/decimal';
import type { ApprovalRequest } from '../../types/approval';
import { RunResult } from '../matching/MatchingSection';
import { useSession } from '../session/SessionContext';
import { actorLabel, APPROVAL_STATUS_DISPLAY, describeApprovalError } from './approvalLabels';
import { useApproval, useDecide, type DecisionInput } from './approvalQueries';
import { DateDisplay, PageHeader, useConfirm, useToast } from '../../components/ui';

/**
 * `/app/approvals/:id` (ui-design §3): what is being approved, the matching run frozen at submission as evidence, and
 * the decision. The server enforces role, maker-checker and routing; this page explains them.
 */
export function ApprovalDetailPage() {
  const { id = '' } = useParams();
  const { state } = useSession();
  const approval = useApproval(id);

  if (approval.isPending) return <LoadingBlock label="Loading approval request…" />;
  if (approval.isError) {
    return (
      <div className="space-y-4">
        {approval.error instanceof ApiError && approval.error.status === 404 ? (
          <div className="py-8 text-center">
            <h1 className="text-xl font-bold text-slate-900">Approval request not found</h1>
            <p className="mt-2 text-slate-600">It does not exist in your demo workspace.</p>
          </div>
        ) : (
          <ErrorBlock error={approval.error} onRetry={() => void approval.refetch()} />
        )}
        <Link to="/app/approvals" className="font-medium text-brand-700 hover:underline">
          Back to approvals
        </Link>
      </div>
    );
  }

  const a = approval.data;
  const display = APPROVAL_STATUS_DISPLAY[a.status];
  const actorId = state.status === 'active' ? state.session.actor.id : '';

  return (
    <div className="max-w-5xl space-y-6">
      <PageHeader
        breadcrumbs={[
          { label: 'Approvals', to: '/app/approvals' },
          { label: a.invoice.reference ?? 'Request' },
        ]}
        title={
          <span className="flex flex-wrap items-center gap-3">
            <span>
              Approval of <span className="font-mono">{a.invoice.reference}</span>
            </span>
            <StatusBadge tone={display.tone} label={display.label} />
          </span>
        }
        description={
          <Link to={`/app/invoices/${a.invoice.id}`} className="text-brand-700 hover:underline">
            Open the invoice with its lines, documents and history
          </Link>
        }
      />

      <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 rounded-2xl border border-line bg-card p-5 text-sm shadow-sm">
        <dt className="text-ink-muted">Supplier</dt>
        <dd>{a.invoice.supplierName ?? '—'}</dd>
        <dt className="text-ink-muted">Invoice no.</dt>
        <dd className="font-mono">{a.invoice.supplierInvoiceNumber}</dd>
        <dt className="text-ink-muted">Total</dt>
        <dd className="font-semibold tabular-nums">
          {formatMoney(a.invoice.totalAmount, a.invoice.currency)}
        </dd>
        <dt className="text-ink-muted">Invoice / due date</dt>
        <dd>
          <DateDisplay value={a.invoice.invoiceDate} mode="date" /> /{' '}
          {a.invoice.dueDate ? <DateDisplay value={a.invoice.dueDate} mode="date" /> : '—'}
        </dd>
        <dt className="text-ink-muted">Revision</dt>
        <dd>{a.invoiceRevision}</dd>
        <dt className="text-ink-muted">Submitted by</dt>
        <dd>
          {actorLabel(a.submittedBy)} on <DateDisplay value={a.submittedAt} />
        </dd>
        <dt className="text-ink-muted">Approver</dt>
        <dd>{a.assignedApprover ? actorLabel(a.assignedApprover) : 'Any other approver'}</dd>
      </dl>

      {a.invoice.revision !== a.invoiceRevision && (
        <p role="note" className="rounded-lg bg-amber-50 px-4 py-2 text-sm text-amber-900">
          This request was for revision {a.invoiceRevision}. The invoice is now at revision{' '}
          {a.invoice.revision}, and the details above show that revision. The evidence below is
          unchanged.
        </p>
      )}

      {/* A new identity starts with a clean form and no message of the previous one. */}
      <DecisionPanel key={`${a.id}-${actorId}`} approval={a} />

      <section aria-labelledby="approval-evidence" className="space-y-3">
        <h2 id="approval-evidence" className="font-semibold text-slate-900">
          Evidence: the matching run at submission
        </h2>
        <p className="text-sm text-slate-600">
          Run automatically when the invoice was submitted and kept unchanged since.
        </p>
        <RunResult result={a.evidence} currency={a.invoice.currency} isLatest />
      </section>
    </div>
  );
}

function DecisionPanel({ approval: a }: { approval: ApprovalRequest }) {
  const decide = useDecide(a.id);
  const confirm = useConfirm();
  const toast = useToast();
  const [text, setText] = useState('');
  const [error, setError] = useState<string>();
  const reference = a.invoice.reference ?? 'this invoice';
  const amount = formatMoney(a.invoice.totalAmount, a.invoice.currency);
  // Only these two are known before trying; an own submission may be tried, and the server refuses it.
  const cannotDecide =
    a.blockedReason === 'NOT_APPROVER' || a.blockedReason === 'ASSIGNED_TO_OTHER';

  const submit = async (input: DecisionInput) => {
    setError(undefined);
    try {
      await decide.mutateAsync(input);
      toast.success(`${reference} ${input.decision === 'APPROVE' ? 'approved' : 'rejected'}.`);
    } catch (e) {
      setError(describeApprovalError(e));
    }
  };

  const onApprove = async () => {
    const comment = text.trim() || undefined;
    const ok = await confirm({
      title: `Approve ${reference} for ${amount}?`,
      message: 'Decisions are final. The invoice can then be handed over for payment.',
      confirmLabel: 'Approve invoice',
    });
    if (ok) await submit({ decision: 'APPROVE', comment });
  };

  const onReject = async () => {
    const reason = text.trim();
    if (reason.length < 10) {
      setError('Write a reason of 10 to 500 characters to reject.');
      return;
    }
    const ok = await confirm({
      title: `Reject ${reference}?`,
      message: (
        <>
          <span className="block">Reason: “{reason}”</span>
          <span className="mt-2 block">
            Decisions are final. The clerk can revise the invoice and submit it again.
          </span>
        </>
      ),
      confirmLabel: 'Reject invoice',
      tone: 'danger',
    });
    if (ok) await submit({ decision: 'REJECT', reason });
  };

  return (
    <section
      aria-labelledby="approval-decision"
      className="space-y-3 rounded-2xl border border-line bg-card p-5 text-sm shadow-sm"
    >
      <h2 id="approval-decision" className="font-semibold text-ink">
        Decision
      </h2>

      {a.decision ? (
        <div role="status">
          <p>
            {APPROVAL_STATUS_DISPLAY[a.decision.decision].label} by{' '}
            {actorLabel(a.decision.decidedBy)} on <DateDisplay value={a.decision.decidedAt} />.
            Decisions are final.
          </p>
          {a.decision.reason && (
            <p className="mt-1 whitespace-pre-line text-ink-muted">“{a.decision.reason}”</p>
          )}
        </div>
      ) : (
        <form noValidate onSubmit={(event) => event.preventDefault()} className="space-y-3">
          {a.blockedReason === 'NOT_APPROVER' && (
            <div id="approval-blocked">
              <ReadOnlyNotice>
                Switch to the Approver or Finance Manager identity to decide.
              </ReadOnlyNotice>
            </div>
          )}
          {a.blockedReason === 'ASSIGNED_TO_OTHER' && (
            <div id="approval-blocked">
              <ReadOnlyNotice>
                This request is assigned to {a.assignedApprover?.displayName ?? 'another approver'}.
              </ReadOnlyNotice>
            </div>
          )}
          {a.blockedReason === 'OWN_SUBMISSION' && (
            <p className="rounded-lg bg-amber-50 px-4 py-2 text-amber-900">
              You submitted this invoice, so the server refuses your decision (maker-checker). Try
              it, then switch to another approver.
            </p>
          )}
          {!cannotDecide && (
            <div>
              <label htmlFor="approval-text" className="block font-medium text-ink">
                Comment or reason
              </label>
              <textarea
                id="approval-text"
                value={text}
                onChange={(event) => setText(event.target.value)}
                rows={3}
                maxLength={500}
                aria-describedby="approval-text-hint"
                className="mt-1 block w-full rounded-lg border border-line px-3 py-2"
              />
              <p id="approval-text-hint" className="mt-1 text-xs text-ink-muted">
                Optional to approve. Required to reject (10 to 500 characters).
              </p>
            </div>
          )}
          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              disabled={cannotDecide || decide.isPending}
              aria-describedby={cannotDecide ? 'approval-blocked' : undefined}
              onClick={() => void onApprove()}
              className="rounded-lg bg-brand-600 px-4 py-2 font-semibold text-white hover:bg-brand-700 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand-600 disabled:cursor-not-allowed disabled:opacity-50"
            >
              Approve
            </button>
            <button
              type="button"
              disabled={cannotDecide || decide.isPending}
              aria-describedby={cannotDecide ? 'approval-blocked' : undefined}
              onClick={() => void onReject()}
              className="rounded-lg border border-red-300 bg-card px-4 py-2 font-medium text-red-800 hover:bg-red-50 focus-visible:outline-2 focus-visible:outline-danger disabled:cursor-not-allowed disabled:opacity-50"
            >
              Reject
            </button>
          </div>
        </form>
      )}

      {error && (
        <p role="alert" className="rounded-lg bg-red-50 px-4 py-2 text-red-800">
          {error}
        </p>
      )}
    </section>
  );
}
