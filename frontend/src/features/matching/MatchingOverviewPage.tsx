import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router';

import { ErrorBlock, LoadingBlock } from '../../components/Feedback';
import { apiGet } from '../../lib/apiClient';
import type { PageResponse } from '../../types/api';
import type { InvoiceSummary } from '../../types/invoice';
import type { ApExceptionSummary } from '../../types/matching';
import { InvoiceStatusBadge, MatchStatusBadge } from '../invoices/InvoiceBadges';
import { DISCREPANCY_INFO } from './discrepancyLabels';

type Filter = 'ALL' | 'EXCEPTION' | 'MATCHED' | 'NOT_MATCHED';

const FILTERS: { key: Filter; label: string }[] = [
  { key: 'ALL', label: 'All' },
  { key: 'EXCEPTION', label: 'Exceptions' },
  { key: 'MATCHED', label: 'Matched' },
  { key: 'NOT_MATCHED', label: 'Not yet matched' },
];

const notMatched = (i: InvoiceSummary) =>
  i.matchStatus === 'NOT_RUN' || i.matchStatus === 'OUTDATED';

/**
 * `/app/matching`: where every invoice stands in three-way matching, with the findings of its open exceptions. Built
 * from the invoice list and the open exceptions (no separate figures); matching itself runs per invoice, on its
 * Matching tab.
 */
export function MatchingOverviewPage() {
  const [filter, setFilter] = useState<Filter>('ALL');
  const invoices = useQuery({
    queryKey: ['invoices', 'matching-overview'],
    queryFn: ({ signal }) =>
      apiGet<PageResponse<InvoiceSummary>>('/api/v1/invoices?size=100', { signal }),
    staleTime: 0,
    refetchOnMount: 'always',
  });
  const exceptions = useQuery({
    queryKey: ['exceptions', 'matching-overview'],
    queryFn: ({ signal }) =>
      apiGet<PageResponse<ApExceptionSummary>>('/api/v1/exceptions?size=100', { signal }),
    staleTime: 0,
    refetchOnMount: 'always',
  });

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900">Three-way matching</h1>
        <p className="mt-1 text-sm text-slate-600">
          Each invoice is compared with its purchase order and the goods received. Open an invoice
          to run matching or to see the comparison line by line.
        </p>
      </div>

      {invoices.isPending ? (
        <LoadingBlock label="Loading invoices…" />
      ) : invoices.isError ? (
        <ErrorBlock error={invoices.error} onRetry={() => void invoices.refetch()} />
      ) : (
        <Overview
          invoices={invoices.data.items}
          more={invoices.data.page.totalElements - invoices.data.items.length}
          exceptions={exceptions.data?.items ?? []}
          filter={filter}
          onFilter={setFilter}
        />
      )}
    </div>
  );
}

function Overview({
  invoices,
  more,
  exceptions,
  filter,
  onFilter,
}: {
  invoices: InvoiceSummary[];
  more: number;
  exceptions: ApExceptionSummary[];
  filter: Filter;
  onFilter: (filter: Filter) => void;
}) {
  const matched = invoices.filter((i) => i.matchStatus === 'MATCHED').length;
  const withExceptions = invoices.filter((i) => i.matchStatus === 'EXCEPTION').length;
  const pending = invoices.filter(notMatched).length;
  const shown = invoices.filter((i) =>
    filter === 'ALL' ? true : filter === 'NOT_MATCHED' ? notMatched(i) : i.matchStatus === filter,
  );
  const findings = (invoiceId: string) =>
    exceptions.filter((e) => e.status === 'OPEN' && e.invoice.id === invoiceId);

  return (
    <>
      <ul className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4" aria-label="Matching figures">
        <Tile label="Invoices" value={invoices.length} tone="text-slate-900" />
        <Tile label="Matched" value={matched} tone="text-emerald-700" />
        <Tile label="With exceptions" value={withExceptions} tone="text-rose-700" />
        <Tile label="Not yet matched" value={pending} tone="text-amber-700" />
      </ul>

      <section
        aria-labelledby="matching-results-heading"
        className="rounded-2xl border border-slate-200 bg-white shadow-sm"
      >
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 px-5 py-4">
          <h2 id="matching-results-heading" className="font-semibold text-slate-900">
            Results by invoice
          </h2>
          <div className="flex flex-wrap gap-2" role="group" aria-label="Show">
            {FILTERS.map((f) => (
              <button
                key={f.key}
                type="button"
                aria-pressed={filter === f.key}
                onClick={() => onFilter(f.key)}
                className={`rounded-full px-3 py-1 text-sm font-medium ${
                  filter === f.key
                    ? 'bg-brand-700 text-white'
                    : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                }`}
              >
                {f.label}
              </button>
            ))}
          </div>
        </div>
        {shown.length === 0 ? (
          <p className="px-5 py-8 text-center text-sm text-slate-600">No invoices in this view.</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="stack-table w-full text-left text-sm">
              <caption className="sr-only">Matching result per invoice</caption>
              <thead className="border-b border-slate-200 bg-slate-50 text-xs tracking-wide text-slate-500 uppercase">
                <tr>
                  <th scope="col" className="px-5 py-2 font-medium">
                    Invoice
                  </th>
                  <th scope="col" className="px-5 py-2 font-medium">
                    Purchase order
                  </th>
                  <th scope="col" className="px-5 py-2 font-medium">
                    Status
                  </th>
                  <th scope="col" className="px-5 py-2 font-medium">
                    Result
                  </th>
                  <th scope="col" className="px-5 py-2 font-medium">
                    Key findings
                  </th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {shown.map((i) => {
                  const open = findings(i.id);
                  return (
                    <tr key={i.id} className="hover:bg-slate-50">
                      <td data-label="Invoice" className="px-5 py-3">
                        <Link
                          to={`/app/invoices/${i.id}?tab=matching`}
                          className="font-mono font-medium text-brand-800 hover:underline"
                        >
                          {i.reference}
                        </Link>
                        <span className="block text-xs text-slate-500">{i.supplier.name}</span>
                      </td>
                      <td data-label="Purchase order" className="px-5 py-3 font-mono">
                        {i.purchaseOrder?.poNumber ?? '—'}
                      </td>
                      <td data-label="Status" className="px-5 py-3">
                        <InvoiceStatusBadge status={i.status} />
                      </td>
                      <td data-label="Result" className="px-5 py-3">
                        <MatchStatusBadge status={i.matchStatus} />
                      </td>
                      <td data-label="Key findings" className="px-5 py-3 text-slate-700">
                        {open.length > 0
                          ? open
                              .map(
                                (e) =>
                                  DISCREPANCY_INFO[e.code].title +
                                  (e.invoiceLine !== null ? ` (line ${e.invoiceLine})` : ''),
                              )
                              .join('; ')
                          : i.matchStatus === 'MATCHED'
                            ? 'All rules agree'
                            : i.matchStatus === 'OUTDATED'
                              ? 'The data changed after the last run'
                              : i.matchStatus === 'NOT_RUN'
                                ? 'Not run yet'
                                : '—'}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
        {more > 0 && (
          <p className="border-t border-slate-200 px-5 py-3 text-xs text-slate-500">
            Showing the first {invoices.length} invoices; {more} more are on the Invoices page.
          </p>
        )}
      </section>
    </>
  );
}

function Tile({ label, value, tone }: { label: string; value: number; tone: string }) {
  return (
    <li className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
      <span className="block text-sm font-medium text-slate-600">{label}</span>
      <span className={`mt-2 block text-3xl font-bold tabular-nums ${tone}`}>{value}</span>
    </li>
  );
}
