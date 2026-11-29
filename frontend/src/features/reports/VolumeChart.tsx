import { ErrorBlock, LoadingBlock } from '../../components/Feedback';
import { formatDate } from '../../lib/dates';
import { BarChart } from '../dashboard/charts';
import { useDashboardSummary } from '../dashboard/dashboardQueries';

function weekLabel(isoDate: string): string {
  return new Date(`${isoDate}T00:00:00Z`).toLocaleDateString('en-GB', {
    day: 'numeric',
    month: 'short',
    timeZone: 'UTC',
  });
}

/**
 * Invoices per week by invoice date in the report's period (moved here from the dashboard in the redesign), from the
 * dashboard summary's `invoiceVolume` with the same `from`/`to`.
 */
export function VolumeChart({ query }: { query: string }) {
  const summary = useDashboardSummary(query);
  return (
    <section
      aria-labelledby="report-volume"
      className="space-y-3 rounded-2xl border border-line bg-card p-5 shadow-sm"
    >
      <div>
        <h2 id="report-volume" className="font-semibold text-ink">
          Invoice volume per week
        </h2>
        <p className="text-xs text-ink-muted">Invoices by invoice date, any status</p>
      </div>
      {summary.isPending ? (
        <LoadingBlock label="Loading the weekly volume…" />
      ) : summary.isError ? (
        <ErrorBlock error={summary.error} onRetry={() => void summary.refetch()} />
      ) : (
        <Bars summary={summary.data} />
      )}
    </section>
  );
}

function Bars({
  summary: s,
}: {
  summary: NonNullable<ReturnType<typeof useDashboardSummary>['data']>;
}) {
  const weeks = s.invoiceVolume.map((w) => ({
    label: weekLabel(w.weekStart),
    value: w.invoices,
    description: `Week of ${w.weekStart}`,
  }));
  const range = `${formatDate(s.period.from)} – ${formatDate(s.period.to)}`;
  const first = weeks[0]?.label ?? '';
  const last = weeks[weeks.length - 1]?.label ?? '';
  return (
    <BarChart
      bars={weeks}
      summary={`${s.period.invoiceCount} invoices dated ${range}, weeks of ${first} to ${last}.`}
    />
  );
}
