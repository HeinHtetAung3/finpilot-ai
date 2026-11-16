export type StatusTone = 'up' | 'down' | 'pending' | 'neutral' | 'info' | 'warn';

const toneClasses: Record<StatusTone, { pill: string; dot: string }> = {
  up: { pill: 'bg-emerald-50 text-emerald-800 ring-emerald-600/20', dot: 'bg-emerald-500' },
  down: { pill: 'bg-rose-50 text-rose-800 ring-rose-600/20', dot: 'bg-rose-500' },
  pending: {
    pill: 'bg-slate-100 text-slate-700 ring-slate-500/20',
    dot: 'bg-slate-400 animate-pulse',
  },
  neutral: { pill: 'bg-slate-100 text-slate-700 ring-slate-500/20', dot: 'bg-slate-400' },
  info: { pill: 'bg-sky-50 text-sky-800 ring-sky-600/20', dot: 'bg-sky-500' },
  warn: { pill: 'bg-amber-50 text-amber-800 ring-amber-600/20', dot: 'bg-amber-500' },
};

/** Coloured pill with a text label — colour is never the only signal (accessibility). */
export function StatusBadge({ tone, label }: { tone: StatusTone; label: string }) {
  const classes = toneClasses[tone];
  return (
    <span
      className={`inline-flex shrink-0 items-center gap-1.5 rounded-full px-2.5 py-0.5 text-xs font-medium ring-1 ring-inset ${classes.pill}`}
    >
      <span aria-hidden="true" className={`h-2 w-2 rounded-full ${classes.dot}`} />
      {label}
    </span>
  );
}
