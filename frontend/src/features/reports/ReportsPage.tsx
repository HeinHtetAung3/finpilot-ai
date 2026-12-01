import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { CircleCheck, Clock, FileText, TriangleAlert } from 'lucide-react';
import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock } from '../../components/Feedback';
import { StatusBadge, type StatusTone } from '../../components/StatusBadge';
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
import { formatMinutes } from './formatMinutes';
import { ReportSection } from './ReportSection';
import { WeeklyVolume } from './WeeklyVolume';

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
 * together. Numbers and tables only, no charts: four headline figures, then the detail. Read-only, no export.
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

/** A count's part of a total, in whole percent; a dash when there is no total. */
function share(value: number, total: number): string {
  return total === 0 ? '—' : `${Math.round((value / total) * 100)}%`;
}

const plural = (n: number, word: string) => `${n} ${word}${n === 1 ? '' : 's'}`;

interface CountRow {
  label: string;
  value: number;
  /** Pill colour; the label is always spelled out. */
  tone: StatusTone;
}

/** Label as a pill, count and share of the total: the shape of the status and matching tables. */
function countColumns(label: string, total: number): Column<CountRow>[] {
  return [
    { key: 'label', header: label, cell: (r) => <StatusBadge tone={r.tone} label={r.label} /> },
    { key: 'invoices', header: 'Invoices', numeric: true, cell: (r) => r.value },
    { key: 'share', header: 'Share', numeric: true, cell: (r) => share(r.value, total) },
  ];
}

const sum = (rows: { value: number }[]) => rows.reduce((total, row) => total + row.value, 0);

/** The totals row of a count table; the share of a non-empty total is 100% by definition. */
const countFooter = (total: number) => ({
  label: 'Total',
  invoices: total,
  share: total === 0 ? '—' : '100%',
});

const TOTAL_COLUMNS: Column<Report['totalsByCurrency'][number]>[] = [
  { key: 'currency', header: 'Currency', cell: (t) => t.currency },
  { key: 'invoices', header: 'Invoices', numeric: true, cell: (t) => t.invoices },
  {
    key: 'amount',
    header: 'Amount invoiced',
    numeric: true,
    className: 'whitespace-nowrap',
    cell: (t) => <CurrencyDisplay amount={t.totalAmount} currency={t.currency} />,
  },
];

const EXCEPTION_COLUMNS: Column<Report['exceptionsByReason'][number]>[] = [
  { key: 'reason', header: 'Reason', cell: (e) => DISCREPANCY_INFO[e.code].title },
  { key: 'raised', header: 'Raised', numeric: true, cell: (e) => e.raised },
  {
    key: 'open',
    header: 'Still open',
    numeric: true,
    cell: (e) => (e.open > 0 ? <span className="font-semibold text-red-700">{e.open}</span> : 0),
  },
  { key: 'resolved', header: 'Resolved', numeric: true, cell: (e) => e.raised - e.open },
];

const APPROVAL_COLUMNS: Column<{ label: string; shown: string }>[] = [
  { key: 'measure', header: 'Measure', cell: (r) => r.label },
  { key: 'value', header: 'Value', numeric: true, cell: (r) => r.shown },
];

const minutes = (value: number | null) => (value === null ? '—' : formatMinutes(value));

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
  const status: CountRow[] = [
    { label: 'Draft', value: r.status.draft, tone: 'neutral' },
    { label: 'Waiting for approval', value: r.status.pendingApproval, tone: 'warn' },
    { label: 'Approved', value: r.status.approved, tone: 'info' },
    { label: 'Payment-ready', value: r.status.paymentReady, tone: 'up' },
    { label: 'Rejected', value: r.status.rejected, tone: 'down' },
  ];
  const statusTotal = sum(status);
  const matching: CountRow[] = [
    { label: 'Matched', value: r.matching.matched, tone: 'up' },
    { label: 'With exceptions', value: r.matching.exception, tone: 'down' },
    { label: 'Not yet matched', value: r.matching.notMatched, tone: 'warn' },
  ];
  const matchingTotal = sum(matching);
  const judged = r.matching.matched + r.matching.exception;
  const raised = r.exceptionsByReason.reduce((total, e) => total + e.raised, 0);
  const open = r.exceptionsByReason.reduce((total, e) => total + e.open, 0);
  const invoices = r.totalsByCurrency.reduce((total, t) => total + t.invoices, 0);
  const approvals = [
    { label: 'Decided', shown: String(r.approvals.decided) },
    { label: 'Waiting', shown: String(r.approvals.pending) },
    { label: 'Average time', shown: minutes(r.approvals.averageMinutes) },
    { label: 'Longest time', shown: minutes(r.approvals.longestMinutes) },
  ];

  return (
    <div
      className={`space-y-8 ${updating ? 'opacity-60 transition-opacity' : ''}`}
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
          {/* The headline: four figures first, the detail below. Counts only; amounts stay per currency. */}
          <ul aria-label="Headline figures" className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            <li>
              <StatCard
                label="Invoices"
                value={invoices}
                detail={`In ${r.totalsByCurrency.length} ${r.totalsByCurrency.length === 1 ? 'currency' : 'currencies'}, any status`}
                icon={FileText}
              />
            </li>
            <li>
              <StatCard
                label="Matched"
                value={share(r.matching.matched, judged)}
                detail={
                  judged === 0
                    ? 'Nothing matched or blocked yet'
                    : `${r.matching.matched} of the ${judged} invoices matching has judged`
                }
                icon={CircleCheck}
                tone="success"
              />
            </li>
            <li>
              <StatCard
                label="Open exceptions"
                value={open}
                detail={`Of ${plural(raised, 'exception')} raised`}
                icon={TriangleAlert}
                tone={open > 0 ? 'danger' : 'neutral'}
              />
            </li>
            <li>
              <StatCard
                label="Average approval time"
                value={minutes(r.approvals.averageMinutes)}
                detail={`${r.approvals.decided} decided, ${r.approvals.pending} waiting`}
                icon={Clock}
                tone="info"
              />
            </li>
          </ul>

          <div className="grid gap-8 lg:grid-cols-2">
            <ReportSection
              title="Invoice status"
              note={`Current status of the ${plural(statusTotal, 'invoice')}`}
            >
              <DataTable
                caption="Invoice status"
                columns={countColumns('Status', statusTotal)}
                rows={status}
                rowKey={(row) => row.label}
                footer={countFooter(statusTotal)}
              />
            </ReportSection>
            <ReportSection
              title="Three-way matching"
              note={
                judged === 0
                  ? 'Nothing matched or blocked yet'
                  : `${share(r.matching.matched, judged)} matched of the invoices matching has judged`
              }
            >
              <DataTable
                caption="Three-way matching"
                columns={countColumns('Result', matchingTotal)}
                rows={matching}
                rowKey={(row) => row.label}
                footer={countFooter(matchingTotal)}
              />
            </ReportSection>
            <ReportSection
              title="Exceptions by reason"
              note="Raised for these invoices, and how many are still open"
            >
              <DataTable
                caption="Exceptions by reason"
                columns={EXCEPTION_COLUMNS}
                rows={r.exceptionsByReason}
                rowKey={(e) => e.code}
                footer={{ reason: 'Total', raised, open, resolved: raised - open }}
                empty={
                  <p className="text-sm text-ink-muted">
                    No exceptions were raised for these invoices.
                  </p>
                }
              />
            </ReportSection>
            <ReportSection title="Approval time" note="From submission to decision">
              <DataTable
                caption="Approval time"
                columns={APPROVAL_COLUMNS}
                rows={approvals}
                rowKey={(row) => row.label}
              />
            </ReportSection>
          </div>

          <WeeklyVolume query={query} />

          <div className="grid gap-8 lg:grid-cols-2">
            <ReportSection
              title="Totals per currency"
              note="Every invoice in the period, any status; no grand total, because currencies are never added together"
            >
              <DataTable
                caption="Totals per currency"
                columns={TOTAL_COLUMNS}
                rows={r.totalsByCurrency}
                rowKey={(t) => t.currency}
              />
            </ReportSection>
          </div>

          <ReportSection
            title="Amount invoiced per supplier"
            note="Per currency, largest first, at most 10 rows; rejected invoices are left out."
          >
            <DataTable
              caption="Amount invoiced per supplier"
              columns={SUPPLIER_COLUMNS}
              rows={r.suppliers}
              rowKey={(s) => `${s.supplierId}-${s.currency}`}
              empty={
                <p className="text-sm text-ink-muted">Only rejected invoices in this period.</p>
              }
            />
          </ReportSection>
        </>
      )}
    </div>
  );
}
