import { PERIODS, type PeriodKey } from './period';

/** The 4/8/13/26-week presets as a segmented control of toggle buttons (reports). */
export function PeriodSelector({
  period,
  onPeriod,
}: {
  period: PeriodKey;
  onPeriod: (key: PeriodKey) => void;
}) {
  return (
    <div
      role="group"
      aria-label="Period"
      className="inline-flex rounded-xl border border-line bg-card p-1 shadow-sm"
    >
      {PERIODS.map((p) => (
        <button
          key={p.key}
          type="button"
          aria-pressed={period === p.key}
          onClick={() => onPeriod(p.key)}
          className={`rounded-lg px-2 py-1.5 text-xs font-medium sm:px-3 sm:text-sm whitespace-nowrap transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand-600 ${
            period === p.key
              ? 'bg-brand-600 text-white shadow-sm'
              : 'text-ink-muted hover:bg-page hover:text-ink'
          }`}
        >
          {p.label}
        </button>
      ))}
    </div>
  );
}
