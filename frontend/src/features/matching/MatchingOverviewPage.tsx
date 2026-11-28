import { useQuery } from '@tanstack/react-query';
import { CircleCheck, CircleDashed, FileText, TriangleAlert } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'react-router';

import { ErrorBlock } from '../../components/Feedback';
import { CardSkeleton, type Column, DataTable, PageHeader, StatCard } from '../../components/ui';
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
      <PageHeader
        title="Three-way matching"
        description="Each invoice is compared with its purchase order and the goods received. Open an invoice to run matching or to see the comparison line by line."
      />

      {invoices.isPending ? (
        <CardSkeleton label="Loading invoices…" />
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
        <li>
          <StatCard label="Invoices" value={invoices.length} icon={FileText} tone="brand" />
        </li>
        <li>
          <StatCard label="Matched" value={matched} icon={CircleCheck} tone="success" />
        </li>
        <li>
          <StatCard
            label="With exceptions"
            value={withExceptions}
            icon={TriangleAlert}
            tone="danger"
          />
        </li>
        <li>
          <StatCard label="Not yet matched" value={pending} icon={CircleDashed} tone="warning" />
        </li>
      </ul>

      <section aria-labelledby="matching-results-heading" className="space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 id="matching-results-heading" className="font-semibold text-ink">
            Results by invoice
          </h2>
          <div className="flex flex-wrap gap-2" role="group" aria-label="Show">
            {FILTERS.map((f) => (
              <button
                key={f.key}
                type="button"
                aria-pressed={filter === f.key}
                onClick={() => onFilter(f.key)}
                className={`rounded-full px-3 py-1 text-sm font-medium focus-visible:outline-2 focus-visible:outline-brand-600 ${
                  filter === f.key
                    ? 'bg-brand-600 text-white'
                    : 'bg-card text-ink ring-1 ring-line hover:bg-page'
                }`}
              >
                {f.label}
              </button>
            ))}
          </div>
        </div>
        <DataTable
          caption="Matching result per invoice"
          columns={columns(findings)}
          rows={shown}
          rowKey={(i) => i.id}
          empty={
            <p className="rounded-2xl border border-line bg-card px-5 py-8 text-center text-sm text-ink-muted">
              No invoices in this view.
            </p>
          }
        />
        {more > 0 && (
          <p className="text-xs text-ink-muted">
            Showing the first {invoices.length} invoices; {more} more are on the Invoices page.
          </p>
        )}
      </section>
    </>
  );
}

function keyFindings(invoice: InvoiceSummary, open: ApExceptionSummary[]): string {
  if (open.length > 0) {
    return open
      .map(
        (e) =>
          DISCREPANCY_INFO[e.code].title +
          (e.invoiceLine !== null ? ` (line ${e.invoiceLine})` : ''),
      )
      .join('; ');
  }
  switch (invoice.matchStatus) {
    case 'MATCHED':
      return 'All rules agree';
    case 'OUTDATED':
      return 'The data changed after the last run';
    case 'NOT_RUN':
      return 'Not run yet';
    default:
      return '—';
  }
}

function columns(findings: (invoiceId: string) => ApExceptionSummary[]): Column<InvoiceSummary>[] {
  return [
    {
      key: 'invoice',
      header: 'Invoice',
      cell: (i) => (
        <>
          <Link
            to={`/app/invoices/${i.id}?tab=matching`}
            className="font-mono font-medium text-brand-700 hover:underline"
          >
            {i.reference}
          </Link>
          <span className="block text-xs text-ink-muted">{i.supplier.name}</span>
        </>
      ),
    },
    {
      key: 'po',
      header: 'Purchase order',
      className: 'font-mono',
      cell: (i) => i.purchaseOrder?.poNumber ?? '—',
    },
    { key: 'status', header: 'Status', cell: (i) => <InvoiceStatusBadge status={i.status} /> },
    { key: 'result', header: 'Result', cell: (i) => <MatchStatusBadge status={i.matchStatus} /> },
    { key: 'findings', header: 'Key findings', cell: (i) => keyFindings(i, findings(i.id)) },
  ];
}
