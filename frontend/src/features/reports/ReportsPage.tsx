import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Banknote } from 'lucide-react';
import type { ReactNode } from 'react';
import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock } from '../../components/Feedback';
import {
  CardSkeleton,
  type Column,
  CurrencyDisplay,
  DataTable,
  PageHeader,
  StatCard,
} from '../../components/ui';
import { apiGet } from '../../lib/apiClient';
import { formatDate } from '../../lib/dates';
import type { Report } from '../../types/report';
import { DEFAULT_PERIOD, isPeriodKey, type PeriodKey, periodQuery } from '../dashboard/period';
import { PeriodSelector } from '../dashboard/PeriodSelector';
import { DISCREPANCY_INFO } from '../matching/discrepancyLabels';
import { Bars } from './Bars';
import { formatMinutes } from './formatMinutes';
import { VolumeChart } from './VolumeChart';

/** Reports are always read fresh: every change in the workspace can move them. */
function useReport(query: string) {
  return useQuery({
    queryKey: ['reports', query],
    queryFn: ({ signal }) => apiGet<Report>(`/api/v1/reports${query}`, { signal }),
    staleTime: 0,
    refetchOnMount: 'always',
    placeholderData: keepPreviousData,
  });
}

const SUPPLIER_COLUMNS: Column<Report['suppliers'][number]>[] = [
  {
    key: 'supplier',
    header: 'Supplier',
    cell: (s) => (
      <>
        <Link
          to={`/app/suppliers/${s.supplierId}`}
          className="font-medium text-link hover:underline"
        >
          {s.supplierName}
        </Link>
        <span className="block font-mono text-xs text-ink-muted">{s.supplierCode}</span>
      </>
    ),
  },
  { key: 'currency', header: 'Currency', cell: (s) => s.currency },
  { key: 'invoices', header: 'Invoices', numeric: true, cell: (s) => s.invoices },
  {
    key: 'amount',
    header: 'Amount invoiced',
    numeric: true,
    className: 'whitespace-nowrap',
    cell: (s) => <CurrencyDisplay amount={s.totalAmount} currency={s.currency} />,
  },
];

/**
 * `/app/reports` (ui-design §12.4 screen 13, D2): figures about the invoices dated in a period, computed by the server
 * from this workspace's records on every visit. Statuses are current; amounts are per currency and never added
 * together. Read-only, no export.
 */
export function ReportsPage() {
  const [params, setParams] = useSearchParams();
  const requested = params.get('period');
  const period: PeriodKey = isPeriodKey(requested) ? requested : DEFAULT_PERIOD;
  const query = periodQuery(period, new Date());
  const report = useReport(query);

  return (
    <div className="space-y-6">
      <PageHeader
        title="Reports & analytics"
        description="Figures about the invoices dated in the chosen period, computed live from this workspace. Statuses are as of now; amounts are shown per currency and never added across currencies."
        actions={
          <PeriodSelector
            period={period}
            onPeriod={(key) =>
              setParams(key === DEFAULT_PERIOD ? {} : { period: key }, { replace: true })
            }
          />
        }
      />

      {report.isPending ? (
        <CardSkeleton label="Loading the reports…" />
      ) : report.isError ? (
        <ErrorBlock error={report.error} onRetry={() => void report.refetch()} />
      ) : (
        <Body report={report.data} updating={report.isPlaceholderData} query={query} />
      )}
    </div>
  );
}

function Body({
  report: r,
  updating,
  query,
}: {
  report: Report;
  updating: boolean;
  query: string;
}) {
  const range = `${formatDate(r.from)} – ${formatDate(r.to)}`;
  const decidedOrBlocked = r.matching.matched + r.matching.exception;
  return (
    <div
      className={`space-y-6 ${updating ? 'opacity-60 transition-opacity' : ''}`}
      aria-busy={updating || undefined}
    >
      <p className="text-sm text-ink-muted">
        Invoices dated <span data-testid="report-range">{range}</span>
      </p>

      {r.totalsByCurrency.length === 0 ? (
        <EmptyState title="No invoices are dated in this period.">
          Choose a longer period above.
        </EmptyState>
      ) : (
        <>
          <ul aria-label="Totals per currency" className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
            {r.totalsByCurrency.map((t) => (
              <li key={t.currency}>
                <StatCard
                  label={`Invoiced in ${t.currency}`}
                  value={<CurrencyDisplay amount={t.totalAmount} currency={t.currency} />}
                  detail={`${t.invoices} invoice${t.invoices === 1 ? '' : 's'}, any status`}
                  icon={Banknote}
                />
              </li>
            ))}
          </ul>

          <VolumeChart query={query} />

          <div className="grid gap-4 lg:grid-cols-2">
            <Panel title="Invoice status" note="Current status of these invoices">
              <Bars
                label="Invoice status"
                rows={[
                  { label: 'Draft', value: r.status.draft, tone: 'bg-slate-400' },
                  {
                    label: 'Waiting for approval',
                    value: r.status.pendingApproval,
                    tone: 'bg-amber-400',
                  },
                  { label: 'Approved', value: r.status.approved, tone: 'bg-sky-500' },
                  { label: 'Payment-ready', value: r.status.paymentReady, tone: 'bg-emerald-500' },
                  { label: 'Rejected', value: r.status.rejected, tone: 'bg-rose-500' },
                ]}
              />
            </Panel>
            <Panel
              title="Three-way matching"
              note={
                decidedOrBlocked === 0
                  ? 'Nothing matched or blocked yet'
                  : `${Math.round((r.matching.matched / decidedOrBlocked) * 100)}% matched of the invoices matching has judged`
              }
            >
              <Bars
                label="Matching results"
                rows={[
                  { label: 'Matched', value: r.matching.matched, tone: 'bg-emerald-500' },
                  { label: 'With exceptions', value: r.matching.exception, tone: 'bg-rose-500' },
                  { label: 'Not yet matched', value: r.matching.notMatched, tone: 'bg-amber-400' },
                ]}
              />
            </Panel>
            <Panel
              title="Exceptions by reason"
              note="Raised for these invoices, and how many are still open"
            >
              {r.exceptionsByReason.length === 0 ? (
                <p className="text-sm text-ink-muted">
                  No exceptions were raised for these invoices.
                </p>
              ) : (
                <Bars
                  label="Exceptions by reason"
                  rows={r.exceptionsByReason.map((e) => ({
                    label: DISCREPANCY_INFO[e.code].title,
                    value: e.raised,
                    note: `${e.open} still open`,
                    tone: e.open > 0 ? 'bg-rose-500' : 'bg-slate-400',
                  }))}
                />
              )}
            </Panel>
            <Panel title="Approval time" note="From submission to decision">
              <dl aria-label="Approval time figures" className="grid grid-cols-2 gap-4 text-sm">
                <Figure term="Decided" value={r.approvals.decided} />
                <Figure term="Waiting" value={r.approvals.pending} />
                <Figure
                  term="Average"
                  value={
                    r.approvals.averageMinutes === null
                      ? '—'
                      : formatMinutes(r.approvals.averageMinutes)
                  }
                />
                <Figure
                  term="Longest"
                  value={
                    r.approvals.longestMinutes === null
                      ? '—'
                      : formatMinutes(r.approvals.longestMinutes)
                  }
                />
              </dl>
            </Panel>
          </div>

          <section aria-labelledby="report-suppliers" className="space-y-3">
            <div>
              <h2 id="report-suppliers" className="font-semibold text-ink">
                Amount invoiced per supplier
              </h2>
              <p className="text-xs text-ink-muted">
                Per currency, largest first, at most 10 rows; rejected invoices are left out.
              </p>
            </div>
            <DataTable
              caption="Amount invoiced per supplier"
              columns={SUPPLIER_COLUMNS}
              rows={r.suppliers}
              rowKey={(s) => `${s.supplierId}-${s.currency}`}
              empty={
                <p className="text-sm text-ink-muted">Only rejected invoices in this period.</p>
              }
            />
          </section>
        </>
      )}
    </div>
  );
}

function Panel({ title, note, children }: { title: string; note: string; children: ReactNode }) {
  const id = `report-${title.toLowerCase().replace(/[^a-z]+/g, '-')}`;
  return (
    <section
      aria-labelledby={id}
      className="space-y-4 rounded-2xl border border-line bg-card p-5 shadow-sm"
    >
      <div>
        <h2 id={id} className="font-semibold text-ink">
          {title}
        </h2>
        <p className="text-xs text-ink-muted">{note}</p>
      </div>
      {children}
    </section>
  );
}

function Figure({ term, value }: { term: string; value: ReactNode }) {
  return (
    <div>
      <dt className="text-xs text-ink-muted">{term}</dt>
      <dd className="text-xl font-semibold text-ink tabular-nums">{value}</dd>
    </div>
  );
}
