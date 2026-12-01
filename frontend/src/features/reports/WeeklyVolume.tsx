import { ErrorBlock, LoadingBlock } from '../../components/Feedback';
import { formatDate } from '../../lib/dates';
import { useDashboardSummary } from '../dashboard/dashboardQueries';
import { ReportSection } from './ReportSection';

function shortWeek(isoDate: string): string {
  return new Date(`${isoDate}T00:00:00Z`).toLocaleDateString('en-US', {
    month: 'short',
    day: 'numeric',
    timeZone: 'UTC',
  });
}

/**
 * Invoices per week by invoice date in the report's period, as one compact row of week tiles (numbers, not a chart)
 * that wraps on narrow screens, from the dashboard summary's `invoiceVolume` with the same `from`/`to`.
 */
export function WeeklyVolume({ query }: { query: string }) {
  const summary = useDashboardSummary(query);
  const count = summary.data?.period.invoiceCount;
  const note =
    count === undefined
      ? 'Invoices by invoice date, any status'
      : `${count} invoice${count === 1 ? '' : 's'} by invoice date, any status; weeks start on Monday`;
  return (
    <ReportSection title="Invoices per week" note={note}>
      {summary.isPending ? (
        <LoadingBlock label="Loading the invoices per week…" />
      ) : summary.isError ? (
        <ErrorBlock error={summary.error} onRetry={() => void summary.refetch()} />
      ) : (
        <ol
          aria-label="Invoices per week"
          className="grid grid-cols-4 gap-2 sm:grid-cols-7 lg:grid-cols-9 xl:grid-cols-13"
        >
          {summary.data.invoiceVolume.map((w) => (
            <li
              key={w.weekStart}
              aria-label={`Week of ${formatDate(w.weekStart)}: ${w.invoices} invoice${w.invoices === 1 ? '' : 's'}`}
              className={`rounded-xl border px-2 py-2 text-center ${
                w.invoices > 0 ? 'border-brand-200 bg-brand-50' : 'border-line bg-card'
              }`}
            >
              <span aria-hidden="true" className="block text-[11px] text-ink-muted">
                {shortWeek(w.weekStart)}
              </span>
              <span
                aria-hidden="true"
                className={`block text-lg font-semibold tabular-nums ${
                  w.invoices > 0 ? 'text-ink' : 'text-ink-muted'
                }`}
              >
                {w.invoices}
              </span>
            </li>
          ))}
        </ol>
      )}
    </ReportSection>
  );
}
