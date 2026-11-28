import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock } from '../../components/Feedback';
import { StatusBadge } from '../../components/StatusBadge';
import { TabPanel, Tabs } from '../../components/Tabs';
import {
  type Column,
  CurrencyDisplay,
  DataTable,
  DateDisplay,
  PageHeader,
  Pagination,
  TableSkeleton,
} from '../../components/ui';
import type { ApprovalListParams, ApprovalSummary } from '../../types/approval';
import { useSession } from '../session/SessionContext';
import { actorLabel, APPROVAL_STATUS_DISPLAY, BLOCK_HINTS } from './approvalLabels';
import { useApprovals, usePendingApprovalCount } from './approvalQueries';

type QueueKey = NonNullable<ApprovalListParams['status']>;
const STATUSES: QueueKey[] = ['PENDING', 'APPROVED', 'REJECTED', 'ALL'];
const TAB_LABELS: Record<QueueKey, string> = {
  PENDING: 'Pending',
  APPROVED: 'Approved',
  REJECTED: 'Rejected',
  ALL: 'All',
};

function nextStep(a: ApprovalSummary) {
  if (a.decision) {
    return (
      <span className="text-ink-muted">
        {APPROVAL_STATUS_DISPLAY[a.decision.decision].label} by {actorLabel(a.decision.decidedBy)}
        {a.decision.reason && `: “${a.decision.reason}”`}
      </span>
    );
  }
  if (a.status !== 'PENDING') return null;
  return a.blockedReason === null ? (
    <span className="font-medium text-brand-700">You can decide this request</span>
  ) : (
    a.blockedReason !== 'DECIDED' && (
      <span className="text-ink-muted">{BLOCK_HINTS[a.blockedReason]}</span>
    )
  );
}

const COLUMNS: Column<ApprovalSummary>[] = [
  {
    key: 'invoice',
    header: 'Invoice',
    cell: (a) => (
      <>
        <Link
          to={`/app/approvals/${a.id}`}
          className="font-mono font-medium text-brand-700 hover:underline"
          aria-label={`Request for ${a.invoice.reference}, revision ${a.invoiceRevision}`}
        >
          {a.invoice.reference}
        </Link>
        {a.invoiceRevision > 1 && (
          <span className="block text-xs text-ink-muted">revision {a.invoiceRevision}</span>
        )}
      </>
    ),
  },
  { key: 'supplier', header: 'Supplier', cell: (a) => a.invoice.supplierName ?? '—' },
  {
    key: 'amount',
    header: 'Amount',
    numeric: true,
    className: 'whitespace-nowrap',
    cell: (a) => <CurrencyDisplay amount={a.invoice.totalAmount} currency={a.invoice.currency} />,
  },
  {
    key: 'submitted',
    header: 'Submitted',
    cell: (a) => (
      <>
        Submitted by {actorLabel(a.submittedBy)}
        <span className="block text-xs text-ink-muted">
          <DateDisplay value={a.submittedAt} mode="relative" />
          {a.assignedApprover && ` · assigned to ${a.assignedApprover.displayName}`}
        </span>
      </>
    ),
  },
  {
    key: 'status',
    header: 'Status',
    cell: (a) => {
      const display = APPROVAL_STATUS_DISPLAY[a.status];
      return <StatusBadge tone={display.tone} label={display.label} />;
    },
  },
  { key: 'next', header: 'Decision', cell: nextStep },
];

/**
 * `/app/approvals`: the approval queue (BR-09) in tabs (Pending, Approved, Rejected, All; `?status=`), pending first,
 * oldest first. Every identity may read it. Who may decide is computed by the server per identity.
 */
export function ApprovalsListPage() {
  const [params, setParams] = useSearchParams();
  useSession(); // re-render (and refetch) on an identity switch: who may decide depends on the identity
  const rawStatus = params.get('status');
  const status: QueueKey = STATUSES.includes(rawStatus as QueueKey)
    ? (rawStatus as QueueKey)
    : 'PENDING';
  const page = Math.max(0, Number(params.get('page') ?? 0) || 0);
  const approvals = useApprovals({ status, page });
  const pending = usePendingApprovalCount(true);
  const data = approvals.data;

  const update = (next: { status?: QueueKey; page?: number }) => {
    const merged = new URLSearchParams(params);
    if (next.status !== undefined) {
      if (next.status === 'PENDING') merged.delete('status');
      else merged.set('status', next.status);
    }
    if (next.page) merged.set('page', String(next.page));
    else merged.delete('page');
    setParams(merged, { replace: next.status !== undefined });
  };

  return (
    <div className="space-y-6">
      <PageHeader
        title="Approvals"
        description="Matched invoices waiting for a decision. Nobody can decide an invoice they submitted themselves (maker-checker)."
      />

      <Tabs
        label="Approval requests"
        items={STATUSES.map((s) => ({
          key: s,
          label: TAB_LABELS[s],
          count: s === 'PENDING' ? pending : undefined,
          countLabel: 'pending',
        }))}
        selected={status}
        onSelect={(key) => update({ status: key, page: 0 })}
      >
        {(panel) => (
          <TabPanel panel={panel}>
            {approvals.isPending ? (
              <TableSkeleton label="Loading approvals…" columns={6} />
            ) : approvals.isError ? (
              <ErrorBlock error={approvals.error} onRetry={() => void approvals.refetch()} />
            ) : (
              data && (
                <div className="space-y-4">
                  <DataTable
                    caption="Approvals"
                    columns={COLUMNS}
                    rows={data.items}
                    rowKey={(a) => a.id}
                    busy={approvals.isFetching}
                    empty={
                      <EmptyState
                        title={
                          status === 'PENDING'
                            ? 'No pending approvals.'
                            : 'No requests match your filter.'
                        }
                      >
                        {status === 'PENDING' && (
                          <p>As the AP Clerk, submit a matched draft invoice to fill the queue.</p>
                        )}
                      </EmptyState>
                    }
                  />
                  {data.items.length > 0 && (
                    <Pagination
                      page={data.page}
                      noun="request"
                      onPage={(p) => update({ page: p })}
                    />
                  )}
                </div>
              )
            )}
          </TabPanel>
        )}
      </Tabs>
    </div>
  );
}
