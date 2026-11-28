import { GitCompareArrows } from 'lucide-react';
import { Link } from 'react-router';

import { EmptyState, ErrorBlock } from '../../components/Feedback';
import { StatusBadge } from '../../components/StatusBadge';
import { type Column, DataTable, DateDisplay, TableSkeleton } from '../../components/ui';
import type { ApExceptionSummary } from '../../types/matching';
import { DISCREPANCY_INFO } from '../matching/discrepancyLabels';
import { useInvoiceExceptions } from '../matching/matchingQueries';

const COLUMNS: Column<ApExceptionSummary>[] = [
  {
    key: 'finding',
    header: 'Finding',
    cell: (e) => (
      <>
        <Link to={`/app/exceptions/${e.id}`} className="font-medium text-brand-700 hover:underline">
          {DISCREPANCY_INFO[e.code].title}
        </Link>
        <span className="block text-xs text-ink-muted">{e.message}</span>
      </>
    ),
  },
  {
    key: 'line',
    header: 'Line',
    numeric: true,
    cell: (e) => (e.invoiceLine === null ? '—' : e.invoiceLine),
  },
  {
    key: 'severity',
    header: 'Severity',
    cell: (e) =>
      e.severity === 'BLOCKING' ? (
        <StatusBadge tone="down" label="Blocks submission" />
      ) : (
        <StatusBadge tone="warn" label="Warning" />
      ),
  },
  {
    key: 'status',
    header: 'Status',
    cell: (e) => (
      <StatusBadge
        tone={e.status === 'OPEN' ? 'down' : 'neutral'}
        label={e.status === 'OPEN' ? 'Open' : 'Resolved'}
      />
    ),
  },
  {
    key: 'opened',
    header: 'Opened',
    className: 'whitespace-nowrap',
    cell: (e) => <DateDisplay value={e.openedAt} mode="relative" />,
  },
  {
    key: 'notes',
    header: 'Notes',
    numeric: true,
    cell: (e) => e.noteCount,
  },
];

/**
 * The invoice's Exceptions tab (ui-design §12.4, screen 6): every finding of matching for this invoice, open ones
 * first. Exceptions are never closed by hand (business-workflows §4): the way out is to correct the data and run
 * matching again, so the tab says that and links to the Matching tab.
 */
export function InvoiceExceptionsTab({
  invoiceId,
  canManage,
  onOpenMatching,
}: {
  invoiceId: string;
  canManage: boolean;
  onOpenMatching: () => void;
}) {
  const exceptions = useInvoiceExceptions(invoiceId);

  if (exceptions.isPending) return <TableSkeleton label="Loading exceptions…" columns={6} />;
  if (exceptions.isError) {
    return <ErrorBlock error={exceptions.error} onRetry={() => void exceptions.refetch()} />;
  }

  const items = exceptions.data.items;
  const open = items.filter((e) => e.status === 'OPEN');
  const rows = [...open, ...items.filter((e) => e.status !== 'OPEN')];

  return (
    <section aria-labelledby="invoice-exceptions" className="space-y-4">
      <h2 id="invoice-exceptions" className="sr-only">
        Exceptions
      </h2>
      {open.length > 0 && (
        <div
          role="note"
          className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-900"
        >
          <p>
            <strong className="font-semibold">
              {open.length} open exception{open.length === 1 ? '' : 's'} block
              {open.length === 1 ? 's' : ''} submission.
            </strong>{' '}
            {canManage
              ? 'Correct the purchase order, the receipts or the invoice, then run matching again; exceptions that no longer apply are resolved by that run.'
              : 'The AP clerk clears them by correcting the data and running matching again.'}
          </p>
          <button
            type="button"
            onClick={onOpenMatching}
            className="inline-flex items-center gap-2 rounded-lg border border-amber-300 bg-card px-3 py-1.5 font-medium text-amber-900 hover:bg-amber-100 focus-visible:outline-2 focus-visible:outline-amber-700"
          >
            <GitCompareArrows aria-hidden="true" className="h-4 w-4" />
            Go to matching
          </button>
        </div>
      )}
      <DataTable
        caption="Exceptions of this invoice"
        columns={COLUMNS}
        rows={rows}
        rowKey={(e) => e.id}
        busy={exceptions.isFetching}
        empty={
          <EmptyState title="No exceptions for this invoice.">
            Exceptions appear here when matching finds a difference with the purchase order or the
            receipts.
          </EmptyState>
        }
      />
    </section>
  );
}
