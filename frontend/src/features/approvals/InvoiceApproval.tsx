import { useState, type ReactNode } from 'react';
import { Link } from 'react-router';

import { ErrorBlock, LoadingBlock } from '../../components/Feedback';
import { StatusBadge } from '../../components/StatusBadge';
import type { ApprovalSummary } from '../../types/approval';
import type { Invoice } from '../../types/invoice';
import type { MatchingResult } from '../../types/matching';
import { DISCREPANCY_INFO } from '../matching/discrepancyLabels';
import { useSession } from '../session/SessionContext';
import { blockingResult } from './approvalApi';
import { actorLabel, APPROVAL_STATUS_DISPLAY, describeApprovalError } from './approvalLabels';
import {
  useInvoiceApprovals,
  useMarkPaymentReady,
  useReviseInvoice,
  useSubmitInvoice,
} from './approvalQueries';
import { useConfirm } from '../../components/ui';

interface InvoiceApprovalProps {
  invoice: Invoice;
  canManage: boolean;
  /** A submission was blocked by this matching run (it is stored, so the matching section should show it). */
  onBlocked: (run: MatchingResult) => void;
}

/**
 * The approval workflow on the invoice detail (WF-31, WF-33, WF-50): submit a draft, see the pending request and the
 * decisions of every revision, revise a rejected invoice, mark an approved one payment-ready.
 */
export function InvoiceApproval({ invoice, canManage, onBlocked }: InvoiceApprovalProps) {
  // A first-revision draft has never been submitted, so there is nothing to load.
  const hasHistory = invoice.status !== 'DRAFT' || invoice.revision > 1;
  const approvals = useInvoiceApprovals(invoice.id, hasHistory);

  return (
    <section aria-labelledby="invoice-approval" className="space-y-3">
      <h2 id="invoice-approval" className="font-semibold text-slate-900">
        Approval
      </h2>

      {invoice.status === 'DRAFT' &&
        (canManage ? (
          <SubmitForm invoice={invoice} onBlocked={onBlocked} />
        ) : (
          <p className="text-sm text-slate-600">This draft has not been submitted.</p>
        ))}
      {invoice.status === 'REJECTED' && canManage && <ReviseAction invoice={invoice} />}
      {invoice.status === 'APPROVED' && canManage && <PaymentReadyAction invoice={invoice} />}
      {invoice.status === 'PAYMENT_READY' && (
        <Panel>
          <p>
            Payment-ready
            {invoice.paymentReadyAt &&
              ` since ${new Date(invoice.paymentReadyAt).toLocaleString()}`}
            . This is a status only: FinPilot never creates a payment.
          </p>
        </Panel>
      )}

      {hasHistory &&
        (approvals.isPending ? (
          <LoadingBlock label="Loading approval history…" />
        ) : approvals.isError ? (
          <ErrorBlock error={approvals.error} onRetry={() => void approvals.refetch()} />
        ) : (
          <ol className="space-y-2" aria-label="Approval history">
            {approvals.data.items.map((a) => (
              <HistoryItem key={a.id} approval={a} />
            ))}
          </ol>
        ))}
    </section>
  );
}

function Panel({ children }: { children: ReactNode }) {
  return (
    <div className="space-y-3 rounded-2xl border border-slate-200 bg-white shadow-sm p-4 text-sm">
      {children}
    </div>
  );
}

function ActionError({ children }: { children: ReactNode }) {
  return (
    <div role="alert" className="rounded-lg bg-rose-50 px-4 py-2 text-sm text-rose-800">
      {children}
    </div>
  );
}

const PRIMARY =
  'rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white hover:bg-brand-800 disabled:opacity-60';

function SubmitForm({
  invoice,
  onBlocked,
}: {
  invoice: Invoice;
  onBlocked: InvoiceApprovalProps['onBlocked'];
}) {
  const { state } = useSession();
  const submit = useSubmitInvoice(invoice.id);
  const [approverId, setApproverId] = useState('');
  const [error, setError] = useState<string>();
  const [blockedBy, setBlockedBy] = useState<MatchingResult>();
  if (state.status !== 'active') return null;
  const { actor, availableActors } = state.session;
  const approvers = availableActors.filter(
    (a) => a.id !== actor.id && a.roles.includes('APPROVER'),
  );

  const onSubmit = async () => {
    setError(undefined);
    setBlockedBy(undefined);
    try {
      await submit.mutateAsync(approverId || undefined);
    } catch (e) {
      const result = blockingResult(e);
      setBlockedBy(result);
      if (result) onBlocked(result);
      else setError(describeApprovalError(e));
    }
  };

  return (
    <Panel>
      <p className="text-slate-700">
        Matching runs again when you submit. Only an invoice that matches on every rule goes to
        approval.
      </p>
      <div className="flex flex-wrap items-end gap-3">
        <div>
          <label htmlFor="submit-approver" className="block font-medium text-slate-800">
            Approver
          </label>
          <select
            id="submit-approver"
            value={approverId}
            onChange={(event) => setApproverId(event.target.value)}
            className="mt-1 rounded-lg border border-slate-300 px-3 py-2"
          >
            <option value="">Any other approver</option>
            {approvers.map((a) => (
              <option key={a.id} value={a.id}>
                {a.displayName} — {a.title}
              </option>
            ))}
          </select>
        </div>
        <button
          type="button"
          onClick={() => void onSubmit()}
          disabled={submit.isPending}
          className={PRIMARY}
        >
          {submit.isPending ? 'Submitting…' : 'Submit for approval'}
        </button>
      </div>
      {blockedBy && (
        <ActionError>
          <p className="font-medium">
            Not submitted: matching run {blockedBy.runNumber} found{' '}
            {blockedBy.discrepancies.length === 1
              ? 'a blocking issue'
              : `${blockedBy.discrepancies.length} blocking issues`}
            .
          </p>
          <ul className="mt-1 list-inside list-disc">
            {blockedBy.discrepancies.map((d, i) => (
              <li key={`${d.code}-${d.invoiceLine}-${i}`}>
                {DISCREPANCY_INFO[d.code].title}
                {d.invoiceLine !== null && ` (line ${d.invoiceLine})`}
              </li>
            ))}
          </ul>
          <p className="mt-1">The full result is under “Three-way matching”. Correct it first.</p>
        </ActionError>
      )}
      {error && <ActionError>{error}</ActionError>}
    </Panel>
  );
}

function ReviseAction({ invoice }: { invoice: Invoice }) {
  const revise = useReviseInvoice(invoice.id);
  const [error, setError] = useState<string>();

  const onRevise = async () => {
    setError(undefined);
    try {
      await revise.mutateAsync();
    } catch (e) {
      setError(describeApprovalError(e));
    }
  };

  return (
    <Panel>
      <p className="text-slate-700">
        Revising opens the invoice as a draft again (revision {invoice.revision + 1}). The rejection
        stays in the history.
      </p>
      <button
        type="button"
        onClick={() => void onRevise()}
        disabled={revise.isPending}
        className={PRIMARY}
      >
        Revise invoice
      </button>
      {error && <ActionError>{error}</ActionError>}
    </Panel>
  );
}

function PaymentReadyAction({ invoice }: { invoice: Invoice }) {
  const mark = useMarkPaymentReady(invoice.id);
  const confirm = useConfirm();
  const [error, setError] = useState<string>();

  const onMark = async () => {
    const ok = await confirm({
      title: `Mark ${invoice.reference} payment-ready?`,
      message: 'This is final and cannot be undone. FinPilot never creates a payment.',
      confirmLabel: 'Mark payment-ready',
    });
    if (!ok) return;
    setError(undefined);
    try {
      await mark.mutateAsync();
    } catch (e) {
      setError(describeApprovalError(e));
    }
  };

  return (
    <Panel>
      <p className="text-slate-700">
        Payment-ready is a final status only: FinPilot never creates a payment.
      </p>
      <button
        type="button"
        onClick={() => void onMark()}
        disabled={mark.isPending}
        className={PRIMARY}
      >
        Mark payment-ready
      </button>
      {error && <ActionError>{error}</ActionError>}
    </Panel>
  );
}

function HistoryItem({ approval: a }: { approval: ApprovalSummary }) {
  const display = APPROVAL_STATUS_DISPLAY[a.status];
  return (
    <li className="rounded-2xl border border-slate-200 bg-white shadow-sm p-4 text-sm">
      <p className="flex flex-wrap items-center gap-2">
        <span className="font-medium text-slate-900">Revision {a.invoiceRevision}</span>
        <StatusBadge tone={display.tone} label={display.label} />
        <Link
          to={`/app/approvals/${a.id}`}
          className="font-medium text-brand-700 hover:underline"
          aria-label={`Open the approval request of revision ${a.invoiceRevision}`}
        >
          {a.canDecide ? 'Review and decide' : 'View request'}
        </Link>
      </p>
      <p className="mt-1 text-slate-600">
        Submitted by {actorLabel(a.submittedBy)} on {new Date(a.submittedAt).toLocaleString()}
        {a.assignedApprover && ` · assigned to ${actorLabel(a.assignedApprover)}`}
      </p>
      {a.decision && (
        <p className="mt-1 text-slate-700">
          {APPROVAL_STATUS_DISPLAY[a.decision.decision].label} by {actorLabel(a.decision.decidedBy)}{' '}
          on {new Date(a.decision.decidedAt).toLocaleString()}
          {a.decision.reason && `: “${a.decision.reason}”`}
        </p>
      )}
    </li>
  );
}
