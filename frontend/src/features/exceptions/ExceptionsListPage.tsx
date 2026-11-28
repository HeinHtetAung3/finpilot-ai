import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock, LoadingBlock } from '../../components/Feedback';
import { StatusBadge } from '../../components/StatusBadge';
import type { DiscrepancyCode, ExceptionListParams } from '../../types/matching';
import { DISCREPANCY_INFO } from '../matching/discrepancyLabels';
import { useExceptions } from './exceptionQueries';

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
  const select = 'mt-1 rounded-lg border border-slate-300 px-3 py-2 text-sm';

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900">Exceptions</h1>
        <p className="mt-1 text-sm text-slate-600">
          Blocking issues found by three-way matching. An exception clears only when the invoice,
          order or receipt is corrected and matching runs again — there is no manual override.
        </p>
      </div>

      <div className="flex flex-wrap items-end gap-3 rounded-2xl border border-slate-200 bg-white shadow-sm p-4">
        <div>
          <label htmlFor="exception-status" className="block text-sm font-medium text-slate-800">
            Status
          </label>
          <select
            id="exception-status"
            value={status}
            onChange={(event) => update({ status: event.target.value, page: 0 })}
            className={select}
          >
            <option value="OPEN">Open</option>
            <option value="RESOLVED">Resolved</option>
            <option value="ALL">All</option>
          </select>
        </div>
        <div>
          <label htmlFor="exception-code" className="block text-sm font-medium text-slate-800">
            Reason
          </label>
          <select
            id="exception-code"
            value={code ?? ''}
            onChange={(event) => update({ code: event.target.value, page: 0 })}
            className={select}
          >
            <option value="">All reasons</option>
            {CODES.map((c) => (
              <option key={c} value={c}>
                {DISCREPANCY_INFO[c].title}
              </option>
            ))}
          </select>
        </div>
      </div>

      {exceptions.isPending ? (
        <LoadingBlock label="Loading exceptions…" />
      ) : exceptions.isError ? (
        <ErrorBlock error={exceptions.error} onRetry={() => void exceptions.refetch()} />
      ) : data && data.items.length === 0 ? (
        <EmptyState
          title={
            status === 'OPEN' && !code
              ? 'No open exceptions — every matched invoice agrees with its order and receipts.'
              : 'No exceptions match your filters.'
          }
        />
      ) : (
        data && (
          <>
            <ul className="space-y-3" aria-label="Exceptions" aria-busy={exceptions.isFetching}>
              {data.items.map((e) => (
                <li
                  key={e.id}
                  className="rounded-2xl border border-slate-200 bg-white shadow-sm p-4 text-sm hover:border-slate-300"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <Link
                      to={`/app/exceptions/${e.id}`}
                      className="font-medium text-brand-800 hover:underline"
                    >
                      {DISCREPANCY_INFO[e.code].title}
                    </Link>
                    <div className="flex items-center gap-2">
                      {e.noteCount > 0 && (
                        <span className="text-xs text-slate-500">
                          {e.noteCount} note{e.noteCount === 1 ? '' : 's'}
                        </span>
                      )}
                      <StatusBadge
                        tone={e.status === 'OPEN' ? 'down' : 'neutral'}
                        label={e.status === 'OPEN' ? 'Open' : 'Resolved'}
                      />
                    </div>
                  </div>
                  <p className="mt-1 text-slate-700">{e.message}</p>
                  <p className="mt-1 text-xs text-slate-500">
                    <Link
                      to={`/app/invoices/${e.invoice.id}`}
                      className="font-mono text-brand-800 hover:underline"
                    >
                      {e.invoice.reference ?? 'Invoice'}
                    </Link>
                    {e.invoiceLine !== null && ` · line ${e.invoiceLine}`} · opened{' '}
                    {new Date(e.openedAt).toLocaleString()}
                    {e.resolvedAt && ` · resolved ${new Date(e.resolvedAt).toLocaleString()}`}
                  </p>
                </li>
              ))}
            </ul>
            <nav aria-label="Pagination" className="flex items-center justify-between text-sm">
              <p className="text-slate-600">
                {data.page.totalElements} exception{data.page.totalElements === 1 ? '' : 's'} · page{' '}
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
