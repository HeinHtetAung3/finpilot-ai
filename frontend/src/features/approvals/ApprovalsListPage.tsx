import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock, LoadingBlock } from '../../components/Feedback';
import { StatusBadge } from '../../components/StatusBadge';
import { formatMoney } from '../../lib/decimal';
import type { ApprovalListParams, ApprovalSummary } from '../../types/approval';
import { useSession } from '../session/SessionContext';
import { actorLabel, APPROVAL_STATUS_DISPLAY, BLOCK_HINTS } from './approvalLabels';
import { useApprovals } from './approvalQueries';

const STATUSES = ['PENDING', 'APPROVED', 'REJECTED', 'ALL'] as const;

/**
 * `/app/approvals`: the approval queue (BR-09). Pending requests by default, oldest first; filter and page in the URL.
 * Every identity may read it. Who may decide is computed by the server per identity.
 */
export function ApprovalsListPage() {
  const [params, setParams] = useSearchParams();
  useSession(); // re-render (and refetch) on an identity switch: who may decide depends on the identity
  const rawStatus = params.get('status');
  const status: NonNullable<ApprovalListParams['status']> = STATUSES.includes(rawStatus as never)
    ? (rawStatus as NonNullable<ApprovalListParams['status']>)
    : 'PENDING';
  const page = Math.max(0, Number(params.get('page') ?? 0) || 0);
  const approvals = useApprovals({ status, page });
  const data = approvals.data;

  const update = (next: { status?: string; page?: number }) => {
    const merged = new URLSearchParams(params);
    if (next.status !== undefined) {
      if (next.status === 'PENDING') merged.delete('status');
      else merged.set('status', next.status);
    }
    if (next.page) merged.set('page', String(next.page));
    else merged.delete('page');
    setParams(merged);
  };

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900">Approvals</h1>
        <p className="mt-1 text-sm text-slate-600">
          Matched invoices waiting for a decision. Nobody can decide an invoice they submitted
          themselves (maker-checker).
        </p>
      </div>

      <div className="rounded-2xl border border-slate-200 bg-white shadow-sm p-4">
        <label htmlFor="approval-status" className="block text-sm font-medium text-slate-800">
          Status
        </label>
        <select
          id="approval-status"
          value={status}
          onChange={(event) => update({ status: event.target.value })}
          className="mt-1 rounded-lg border border-slate-300 px-3 py-2 text-sm"
        >
          <option value="PENDING">Pending</option>
          <option value="APPROVED">Approved</option>
          <option value="REJECTED">Rejected</option>
          <option value="ALL">All</option>
        </select>
      </div>

      {approvals.isPending ? (
        <LoadingBlock label="Loading approvals…" />
      ) : approvals.isError ? (
        <ErrorBlock error={approvals.error} onRetry={() => void approvals.refetch()} />
      ) : data && data.items.length === 0 ? (
        <EmptyState
          title={status === 'PENDING' ? 'No pending approvals.' : 'No requests match your filter.'}
        >
          {status === 'PENDING' && (
            <p>As the AP Clerk, submit a matched draft invoice to fill the queue.</p>
          )}
        </EmptyState>
      ) : (
        data && (
          <>
            <ul className="space-y-3" aria-label="Approvals" aria-busy={approvals.isFetching}>
              {data.items.map((a) => (
                <ApprovalItem key={a.id} approval={a} />
              ))}
            </ul>
            <nav aria-label="Pagination" className="flex items-center justify-between text-sm">
              <p className="text-slate-600">
                {data.page.totalElements} request{data.page.totalElements === 1 ? '' : 's'} · page{' '}
                {data.page.number + 1} of {Math.max(1, data.page.totalPages)}
              </p>
              <div className="flex gap-2">
                <button
                  type="button"
                  disabled={page === 0}
                  onClick={() => update({ page: page - 1 })}
                  className="rounded-lg border border-slate-300 px-3 py-1 disabled:opacity-40"
                >
                  Previous
                </button>
                <button
                  type="button"
                  disabled={page + 1 >= data.page.totalPages}
                  onClick={() => update({ page: page + 1 })}
                  className="rounded-lg border border-slate-300 px-3 py-1 disabled:opacity-40"
                >
                  Next
                </button>
              </div>
            </nav>
          </>
        )
      )}
    </div>
  );
}

function ApprovalItem({ approval: a }: { approval: ApprovalSummary }) {
  const display = APPROVAL_STATUS_DISPLAY[a.status];
  return (
    <li className="rounded-2xl border border-slate-200 bg-white shadow-sm p-4 text-sm hover:border-slate-300">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="font-medium text-slate-900">
          <Link
            to={`/app/approvals/${a.id}`}
            className="font-mono text-brand-800 hover:underline"
            aria-label={`Request for ${a.invoice.reference}, revision ${a.invoiceRevision}`}
          >
            {a.invoice.reference}
          </Link>
          {a.invoiceRevision > 1 && (
            <span className="font-normal text-slate-500"> · revision {a.invoiceRevision}</span>
          )}
          {a.invoice.supplierName && (
            <span className="font-normal text-slate-600"> · {a.invoice.supplierName}</span>
          )}
        </p>
        <div className="flex items-center gap-3">
          <span className="font-medium whitespace-nowrap tabular-nums">
            {formatMoney(a.invoice.totalAmount, a.invoice.currency)}
          </span>
          <StatusBadge tone={display.tone} label={display.label} />
        </div>
      </div>
      <p className="mt-1 text-slate-600">
        Submitted by {actorLabel(a.submittedBy)} on {new Date(a.submittedAt).toLocaleString()}
        {a.assignedApprover && ` · assigned to ${a.assignedApprover.displayName}`}
      </p>
      {a.decision && (
        <p className="mt-1 text-slate-600">
          {APPROVAL_STATUS_DISPLAY[a.decision.decision].label} by {actorLabel(a.decision.decidedBy)}
          {a.decision.reason && `: “${a.decision.reason}”`}
        </p>
      )}
      {a.status === 'PENDING' && (
        <p
          className={`mt-1 text-xs ${a.canDecide ? 'font-medium text-brand-800' : 'text-slate-500'}`}
        >
          {a.blockedReason === null
            ? 'You can decide this request'
            : a.blockedReason !== 'DECIDED' && BLOCK_HINTS[a.blockedReason]}
        </p>
      )}
    </li>
  );
}
