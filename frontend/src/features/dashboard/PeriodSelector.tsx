import { PERIODS, type PeriodKey } from './period';

/** The 4/8/13/26-week presets as a group of toggle buttons (dashboard and reports). */
export function PeriodSelector({
  period,
  onPeriod,
}: {
  period: PeriodKey;
  onPeriod: (key: PeriodKey) => void;
}) {
  return (
    <div role="group" aria-label="Period" className="inline-flex rounded-lg bg-page p-0.5">
      {PERIODS.map((p) => (
        <button
          key={p.key}
          type="button"
          aria-pressed={period === p.key}
          onClick={() => onPeriod(p.key)}
          className={`rounded-md px-2.5 py-1 text-xs font-medium focus-visible:outline-2 focus-visible:outline-brand-600 ${
            period === p.key
              ? 'bg-card text-brand-700 shadow-sm ring-1 ring-line'
              : 'text-ink-muted hover:text-ink'
          }`}
        >
          {p.label}
        </button>
      ))}
    </div>
  );
}
