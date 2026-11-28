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
      <Link to="/app/approvals" className="text-sm font-medium text-brand-700 hover:underline">
        ← Approvals
      </Link>
      <div>
        <h1 className="flex flex-wrap items-center gap-3 text-2xl font-bold tracking-tight text-slate-900">
          <span>
            Approval of <span className="font-mono">{a.invoice.reference}</span>
          </span>
          <StatusBadge tone={display.tone} label={display.label} />
        </h1>
        <p className="mt-1 text-sm text-slate-600">
          <Link to={`/app/invoices/${a.invoice.id}`} className="text-brand-800 hover:underline">
            Open the invoice with its lines, documents and history
          </Link>
        </p>
      </div>

      <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 rounded-2xl border border-slate-200 bg-white shadow-sm p-5 text-sm">
        <dt className="text-slate-500">Supplier</dt>
        <dd>{a.invoice.supplierName ?? '—'}</dd>
        <dt className="text-slate-500">Invoice no.</dt>
        <dd className="font-mono">{a.invoice.supplierInvoiceNumber}</dd>
        <dt className="text-slate-500">Total</dt>
        <dd className="font-semibold tabular-nums">
          {formatMoney(a.invoice.totalAmount, a.invoice.currency)}
        </dd>
        <dt className="text-slate-500">Invoice / due date</dt>
        <dd>
          {a.invoice.invoiceDate} / {a.invoice.dueDate ?? '—'}
        </dd>
        <dt className="text-slate-500">Revision</dt>
        <dd>{a.invoiceRevision}</dd>
        <dt className="text-slate-500">Submitted by</dt>
        <dd>
          {actorLabel(a.submittedBy)} on {new Date(a.submittedAt).toLocaleString()}
        </dd>
        <dt className="text-slate-500">Approver</dt>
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
  const [text, setText] = useState('');
  const [error, setError] = useState<string>();

  const submit = async (input: DecisionInput) => {
    setError(undefined);
    try {
      await decide.mutateAsync(input);
    } catch (e) {
      setError(describeApprovalError(e));
    }
  };

  const onReject = () => {
    const reason = text.trim();
    if (reason.length < 10) {
      setError('Write a reason of 10 to 500 characters to reject.');
      return;
    }
    void submit({ decision: 'REJECT', reason });
  };

  return (
    <section
      aria-labelledby="approval-decision"
      className="space-y-3 rounded-2xl border border-slate-200 bg-white shadow-sm p-5 text-sm"
    >
      <h2 id="approval-decision" className="font-semibold text-slate-900">
        Decision
      </h2>

      {a.decision ? (
        <div role="status">
          <p>
            {APPROVAL_STATUS_DISPLAY[a.decision.decision].label} by{' '}
            {actorLabel(a.decision.decidedBy)} on {new Date(a.decision.decidedAt).toLocaleString()}.
            Decisions are final.
          </p>
          {a.decision.reason && (
            <p className="mt-1 whitespace-pre-line text-slate-700">“{a.decision.reason}”</p>
          )}
        </div>
      ) : a.blockedReason === 'NOT_APPROVER' ? (
        <ReadOnlyNotice>
          Switch to the Approver or Finance Manager identity to decide.
        </ReadOnlyNotice>
      ) : a.blockedReason === 'ASSIGNED_TO_OTHER' ? (
        <ReadOnlyNotice>
          This request is assigned to {a.assignedApprover?.displayName ?? 'another approver'}.
        </ReadOnlyNotice>
      ) : (
        <form noValidate onSubmit={(event) => event.preventDefault()} className="space-y-3">
          {a.blockedReason === 'OWN_SUBMISSION' && (
            <p className="rounded-lg bg-amber-50 px-4 py-2 text-amber-900">
              You submitted this invoice, so the server refuses your decision (maker-checker). Try
              it, then switch to another approver.
            </p>
          )}
          <div>
            <label htmlFor="approval-text" className="block font-medium text-slate-800">
              Comment or reason
            </label>
            <textarea
              id="approval-text"
              value={text}
              onChange={(event) => setText(event.target.value)}
              rows={3}
              maxLength={500}
              aria-describedby="approval-text-hint"
              className="mt-1 block w-full rounded-lg border border-slate-300 px-3 py-2"
            />
            <p id="approval-text-hint" className="mt-1 text-xs text-slate-500">
              Optional to approve. Required to reject (10 to 500 characters).
            </p>
          </div>
          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              disabled={decide.isPending}
              onClick={() =>
                void submit({ decision: 'APPROVE', comment: text.trim() || undefined })
              }
              className="rounded-lg bg-brand-700 px-4 py-2 font-medium text-white hover:bg-brand-800 disabled:opacity-60"
            >
              Approve
            </button>
            <button
              type="button"
              disabled={decide.isPending}
              onClick={onReject}
              className="rounded-lg border border-rose-300 px-4 py-2 font-medium text-rose-800 hover:bg-rose-50 disabled:opacity-60"
            >
              Reject
            </button>
          </div>
        </form>
      )}

      {error && (
        <p role="alert" className="rounded-lg bg-rose-50 px-4 py-2 text-rose-800">
          {error}
        </p>
      )}
    </section>
  );
}
