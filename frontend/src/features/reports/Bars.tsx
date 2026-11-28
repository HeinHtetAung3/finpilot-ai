export interface BarRow {
  label: string;
  value: number;
  /** Shown after the value, e.g. "1 still open". */
  note?: string;
  /** A Tailwind background class for the bar. */
  tone?: string;
}

/**
 * Horizontal bars as a labelled list: each row says its label and number in text, so the bars are decoration only
 * (they are hidden from assistive technology). Bar widths are relative to the largest value.
 */
export function Bars({ label, rows }: { label: string; rows: BarRow[] }) {
  const max = Math.max(1, ...rows.map((r) => r.value));
  return (
    <ul aria-label={label} className="space-y-3">
      {rows.map((row) => (
        <li key={row.label} className="text-sm">
          <div className="flex items-baseline justify-between gap-3">
            <span className="text-ink">{row.label}</span>
            <span className="text-ink tabular-nums">
              <span className="font-semibold">{row.value}</span>
              {row.note && <span className="ml-1 text-xs text-ink-muted">· {row.note}</span>}
            </span>
          </div>
          <div aria-hidden="true" className="mt-1 h-2 overflow-hidden rounded-full bg-page">
            <div
              className={`h-full rounded-full ${row.tone ?? 'bg-brand-600'}`}
              style={{ width: `${(row.value / max) * 100}%` }}
            />
          </div>
        </li>
      ))}
    </ul>
  );
}
