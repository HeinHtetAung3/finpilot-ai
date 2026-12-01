import { ErrorBlock, LoadingBlock } from '../../components/Feedback';
import { type Column, DataTable } from '../../components/ui';
import { formatDate } from '../../lib/dates';
import type { DashboardSummary } from '../../types/dashboard';
import { useDashboardSummary } from '../dashboard/dashboardQueries';
import { ReportSection } from './ReportSection';

type Week = DashboardSummary['invoiceVolume'][number];

const COLUMNS: Column<Week>[] = [
  { key: 'week', header: 'Week starting', cell: (w) => formatDate(w.weekStart) },
  { key: 'invoices', header: 'Invoices', numeric: true, cell: (w) => w.invoices },
];

/**
 * Invoices per week by invoice date in the report's period, as a table, from the dashboard summary's `invoiceVolume`
 * with the same `from`/`to`.
 */
export function VolumeTable({ query }: { query: string }) {
  const summary = useDashboardSummary(query);
  const note = summary.data
    ? `${summary.data.period.invoiceCount} invoice${summary.data.period.invoiceCount === 1 ? '' : 's'} by invoice date, any status`
    : 'Invoices by invoice date, any status';
  return (
    <ReportSection title="Invoices per week" note={note}>
      {summary.isPending ? (
        <LoadingBlock label="Loading the invoices per week…" />
      ) : summary.isError ? (
        <ErrorBlock error={summary.error} onRetry={() => void summary.refetch()} />
      ) : (
        <DataTable
          caption="Invoices per week"
          columns={COLUMNS}
          rows={summary.data.invoiceVolume}
          rowKey={(w) => w.weekStart}
        />
      )}
    </ReportSection>
  );
}
