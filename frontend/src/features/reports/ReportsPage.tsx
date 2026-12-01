import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock } from '../../components/Feedback';
import {
  CardSkeleton,
  type Column,
  CurrencyDisplay,
  DataTable,
  PageHeader,
} from '../../components/ui';
import { apiGet } from '../../lib/apiClient';
import { formatDate } from '../../lib/dates';
import type { Report } from '../../types/report';
import { DEFAULT_PERIOD, isPeriodKey, type PeriodKey, periodQuery } from '../dashboard/period';
import { PeriodSelector } from '../dashboard/PeriodSelector';
import { DISCREPANCY_INFO } from '../matching/discrepancyLabels';
import { formatMinutes } from './formatMinutes';
import { ReportSection } from './ReportSection';
import { VolumeTable } from './VolumeTable';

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
 * together. Every part is a table of figures, not a chart. Read-only, no export.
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

interface CountRow {
  label: string;
  value: number;
}

/** Label, count and share of the total: the shape of the status and matching tables. */
function countColumns(label: string, total: number): Column<CountRow>[] {
  return [
    { key: 'label', header: label, cell: (r) => r.label },
    { key: 'invoices', header: 'Invoices', numeric: true, cell: (r) => r.value },
    { key: 'share', header: 'Share', numeric: true, cell: (r) => share(r.value, total) },
  ];
}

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
  { key: 'open', header: 'Still open', numeric: true, cell: (e) => e.open },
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
    { label: 'Draft', value: r.status.draft },
    { label: 'Waiting for approval', value: r.status.pendingApproval },
    { label: 'Approved', value: r.status.approved },
    { label: 'Payment-ready', value: r.status.paymentReady },
    { label: 'Rejected', value: r.status.rejected },
  ];
  const statusTotal = status.reduce((sum, row) => sum + row.value, 0);
  const matching: CountRow[] = [
    { label: 'Matched', value: r.matching.matched },
    { label: 'With exceptions', value: r.matching.exception },
    { label: 'Not yet matched', value: r.matching.notMatched },
  ];
  const matchingTotal = matching.reduce((sum, row) => sum + row.value, 0);
  const decidedOrBlocked = r.matching.matched + r.matching.exception;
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
          <ReportSection
            title="Totals per currency"
            note="Every invoice dated in the period, any status; never added across currencies"
          >
            <DataTable
              caption="Totals per currency"
              columns={TOTAL_COLUMNS}
              rows={r.totalsByCurrency}
              rowKey={(t) => t.currency}
            />
          </ReportSection>

          <div className="grid gap-8 lg:grid-cols-2">
            <ReportSection
              title="Invoice status"
              note={`Current status of the ${statusTotal} invoice${statusTotal === 1 ? '' : 's'}`}
            >
              <DataTable
                caption="Invoice status"
                columns={countColumns('Status', statusTotal)}
                rows={status}
                rowKey={(row) => row.label}
              />
            </ReportSection>
            <ReportSection
              title="Three-way matching"
              note={
                decidedOrBlocked === 0
                  ? 'Nothing matched or blocked yet'
                  : `${share(r.matching.matched, decidedOrBlocked)} matched of the invoices matching has judged`
              }
            >
              <DataTable
                caption="Three-way matching"
                columns={countColumns('Result', matchingTotal)}
                rows={matching}
                rowKey={(row) => row.label}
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

          {/* Two columns only: half width, like the tables above it. */}
          <div className="grid gap-8 lg:grid-cols-2">
            <VolumeTable query={query} />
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
