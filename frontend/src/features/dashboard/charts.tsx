/**
 * Small SVG charts for the dashboard, drawn from real figures (no chart library). Each chart is an image with a text
 * summary for screen readers, followed by the same values as a visually hidden list.
 */

export interface Bar {
  label: string;
  value: number;
  /** Shown in the screen-reader list, e.g. "Week of 2026-11-23". */
  description: string;
}

export function BarChart({ bars, summary }: { bars: Bar[]; summary: string }) {
  const max = Math.max(1, ...bars.map((b) => b.value));
  const ticks = niceTicks(max);
  const top = ticks[ticks.length - 1];
  const width = 320;
  const height = 160;
  const left = 24;
  const bottom = 20;
  const plotH = height - bottom - 8;
  const slot = (width - left) / bars.length;
  const barW = Math.min(26, slot * 0.6);
  // Long periods label only every few weeks so the axis stays readable; every value is in the list below anyway.
  const labelEvery = bars.length <= 10 ? 1 : Math.ceil(bars.length / 8);

  return (
    <figure>
      <svg
        viewBox={`0 0 ${width} ${height}`}
        role="img"
        aria-label={summary}
        className="h-44 w-full"
        preserveAspectRatio="none"
      >
        {ticks.map((t) => {
          const y = 8 + plotH - (t / top) * plotH;
          return (
            <g key={t}>
              <line
                x1={left}
                x2={width}
                y1={y}
                y2={y}
                className="stroke-slate-200"
                strokeWidth={1}
              />
              <text x={left - 6} y={y + 3} textAnchor="end" className="fill-slate-400 text-[9px]">
                {t}
              </text>
            </g>
          );
        })}
        {bars.map((b, i) => {
          const h = (b.value / top) * plotH;
          const x = left + i * slot + (slot - barW) / 2;
          return (
            <g key={b.label}>
              <rect
                x={x}
                y={8 + plotH - h}
                width={barW}
                height={Math.max(h, b.value > 0 ? 2 : 0)}
                rx={3}
                className="fill-brand-600"
              />
              {i % labelEvery === 0 && (
                <text
                  x={x + barW / 2}
                  y={height - 6}
                  textAnchor="middle"
                  className="fill-slate-500 text-[9px]"
                >
                  {b.label}
                </text>
              )}
            </g>
          );
        })}
      </svg>
      <ul className="sr-only">
        {bars.map((b) => (
          <li key={b.label}>
            {b.description}: {b.value}
          </li>
        ))}
      </ul>
    </figure>
  );
}

export interface Slice {
  label: string;
  value: number;
  /** Tailwind stroke class, e.g. "stroke-brand-600". */
  stroke: string;
  /** Tailwind background class for the legend dot. */
  dot: string;
}

export function Donut({
  slices,
  centre,
  centreLabel,
  summary,
}: {
  slices: Slice[];
  centre: string;
  centreLabel: string;
  summary: string;
}) {
  const total = slices.reduce((sum, s) => sum + s.value, 0);
  const r = 42;
  const circumference = 2 * Math.PI * r;
  let offset = 0;

  return (
    <figure className="flex flex-col items-center gap-4 sm:flex-row">
      <svg viewBox="0 0 120 120" role="img" aria-label={summary} className="h-36 w-36 shrink-0">
        <circle cx={60} cy={60} r={r} fill="none" className="stroke-slate-100" strokeWidth={16} />
        {total > 0 &&
          slices
            .filter((s) => s.value > 0)
            .map((s) => {
              const length = (s.value / total) * circumference;
              const circle = (
                <circle
                  key={s.label}
                  cx={60}
                  cy={60}
                  r={r}
                  fill="none"
                  className={s.stroke}
                  strokeWidth={16}
                  strokeDasharray={`${length} ${circumference - length}`}
                  strokeDashoffset={-offset}
                  transform="rotate(-90 60 60)"
                />
              );
              offset += length;
              return circle;
            })}
        <text x={60} y={58} textAnchor="middle" className="fill-slate-900 text-[22px] font-bold">
          {centre}
        </text>
        <text x={60} y={74} textAnchor="middle" className="fill-slate-500 text-[9px]">
          {centreLabel}
        </text>
      </svg>
      <ul className="space-y-1.5 text-sm" aria-label="Legend">
        {slices.map((s) => (
          <li key={s.label} className="flex items-center gap-2">
            <span aria-hidden="true" className={`h-2.5 w-2.5 rounded-full ${s.dot}`} />
            <span className="text-slate-700">{s.label}</span>
            <span className="ml-auto pl-4 font-medium text-slate-900 tabular-nums">
              {s.value}
              {total > 0 && (
                <span className="ml-1 font-normal text-slate-500">
                  ({Math.round((s.value / total) * 100)}%)
                </span>
              )}
            </span>
          </li>
        ))}
      </ul>
    </figure>
  );
}

/** 0 and up to four round steps covering {@code max}. */
function niceTicks(max: number): number[] {
  const step = max <= 4 ? 1 : max <= 10 ? 2 : max <= 20 ? 5 : Math.ceil(max / 4 / 10) * 10;
  const ticks: number[] = [];
  for (let t = 0; t <= max + step - 1; t += step) ticks.push(t);
  if (ticks[ticks.length - 1] < max) ticks.push(ticks[ticks.length - 1] + step);
  return ticks;
}
