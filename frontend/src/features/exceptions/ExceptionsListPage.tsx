import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock } from '../../components/Feedback';
import { StatusBadge } from '../../components/StatusBadge';
import {
  type Column,
  DataTable,
  DateDisplay,
  FilterBar,
  FilterSelect,
  PageHeader,
  Pagination,
  TableSkeleton,
} from '../../components/ui';
import type {
  ApExceptionSummary,
  DiscrepancyCode,
  ExceptionListParams,
} from '../../types/matching';
import { DISCREPANCY_INFO } from '../matching/discrepancyLabels';
import { useExceptions } from './exceptionQueries';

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
    key: 'invoice',
    header: 'Invoice',
    className: 'whitespace-nowrap',
    cell: (e) => (
      <>
        <Link
          to={`/app/invoices/${e.invoice.id}`}
          className="font-mono text-brand-700 hover:underline"
        >
          {e.invoice.reference ?? 'Invoice'}
        </Link>
        {e.invoiceLine !== null && (
          <span className="block text-xs text-ink-muted">line {e.invoiceLine}</span>
        )}
      </>
    ),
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
    cell: (e) => (
      <>
        <DateDisplay value={e.openedAt} mode="relative" />
        {e.resolvedAt && (
          <span className="block text-xs text-ink-muted">
            resolved <DateDisplay value={e.resolvedAt} mode="relative" />
          </span>
        )}
      </>
    ),
  },
  {
    key: 'notes',
    header: 'Notes',
    numeric: true,
    cell: (e) => (e.noteCount === 0 ? '—' : `${e.noteCount} note${e.noteCount === 1 ? '' : 's'}`),
  },
];

const STATUSES = ['OPEN', 'RESOLVED', 'ALL'] as const;
const CODES = Object.keys(DISCREPANCY_INFO) as DiscrepancyCode[];

/**
 * `/app/exceptions`: the AP exception work queue (BR-08). Open exceptions by default; filters in the URL
 * (`?status=&code=&page=`). Exceptions are never closed here: they clear when the data is corrected and matching runs
 * again (WF-41).
 */
export function ExceptionsListPage() {
  const [params, setParams] = useSearchParams();
  const rawStatus = params.get('status');
  const status: ExceptionListParams['status'] = STATUSES.includes(rawStatus as never)
    ? (rawStatus as ExceptionListParams['status'])
    : 'OPEN';
  const rawCode = params.get('code');
  const code = CODES.includes(rawCode as DiscrepancyCode)
    ? (rawCode as DiscrepancyCode)
    : undefined;
  const page = Math.max(0, Number(params.get('page') ?? 0) || 0);
  const exceptions = useExceptions({ status, code, page });

  const update = (next: Record<string, string | number | undefined>) => {
    const merged = new URLSearchParams(params);
    for (const [key, value] of Object.entries(next)) {
      if (
        value === undefined ||
        value === '' ||
        value === 0 ||
        (key === 'status' && value === 'OPEN')
      ) {
        merged.delete(key);
      } else merged.set(key, String(value));
    }
    setParams(merged);
  };

  const data = exceptions.data;
  const filtered = status !== 'OPEN' || code !== undefined;

  return (
    <div className="space-y-6">
      <PageHeader
        title="Exceptions"
        description="Blocking issues found by three-way matching. An exception clears only when the invoice, order or receipt is corrected and matching runs again — there is no manual override."
      />

      <FilterBar
        label="Filter exceptions"
        onClear={() => setParams(new URLSearchParams())}
        active={filtered}
      >
        <FilterSelect
          label="Status"
          value={status}
          onChange={(event) => update({ status: event.target.value, page: 0 })}
        >
          <option value="OPEN">Open</option>
          <option value="RESOLVED">Resolved</option>
          <option value="ALL">All</option>
        </FilterSelect>
        <FilterSelect
          label="Reason"
          className="min-w-56"
          value={code ?? ''}
          onChange={(event) => update({ code: event.target.value, page: 0 })}
        >
          <option value="">All reasons</option>
          {CODES.map((c) => (
            <option key={c} value={c}>
              {DISCREPANCY_INFO[c].title}
            </option>
          ))}
        </FilterSelect>
      </FilterBar>

      {exceptions.isPending ? (
        <TableSkeleton label="Loading exceptions…" columns={6} />
      ) : exceptions.isError ? (
        <ErrorBlock error={exceptions.error} onRetry={() => void exceptions.refetch()} />
      ) : (
        data && (
          <>
            <DataTable
              caption="Exceptions"
              columns={COLUMNS}
              rows={data.items}
              rowKey={(e) => e.id}
              busy={exceptions.isFetching}
              empty={
                <EmptyState
                  title={
                    status === 'OPEN' && !code
                      ? 'No open exceptions — every matched invoice agrees with its order and receipts.'
                      : 'No exceptions match your filters.'
                  }
                />
              }
            />
            {data.items.length > 0 && (
              <Pagination page={data.page} noun="exception" onPage={(p) => update({ page: p })} />
            )}
          </>
        )
      )}
    </div>
  );
}
