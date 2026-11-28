import type { LucideIcon } from 'lucide-react';
import type { ReactNode } from 'react';
import { Link } from 'react-router';

export type StatTone = 'brand' | 'success' | 'warning' | 'danger' | 'info' | 'neutral';

const tiles: Record<StatTone, string> = {
  brand: 'bg-brand-50 text-brand-700',
  success: 'bg-green-50 text-green-700',
  warning: 'bg-amber-50 text-amber-700',
  danger: 'bg-red-50 text-red-700',
  info: 'bg-blue-50 text-blue-700',
  neutral: 'bg-slate-100 text-slate-600',
};

/**
 * One figure with its label, an optional detail line and icon. With `to` the whole card links to the records behind
 * the figure. Real figures only: no invented trends.
 */
export function StatCard({
  label,
  value,
  detail,
  icon: Icon,
  tone = 'brand',
  to,
}: {
  label: string;
  value: ReactNode;
  detail?: ReactNode;
  icon?: LucideIcon;
  tone?: StatTone;
  to?: string;
}) {
  const body = (
    <>
      <span className="flex items-start justify-between gap-3">
        <span className="text-sm font-medium text-ink-muted">{label}</span>
        {Icon && (
          <span
            aria-hidden="true"
            className={`flex h-9 w-9 shrink-0 items-center justify-center rounded-xl ${tiles[tone]}`}
          >
            <Icon className="h-[18px] w-[18px]" />
          </span>
        )}
      </span>
      <span className="mt-1 block text-3xl font-semibold text-ink tabular-nums">{value}</span>
      {detail && <span className="mt-1 block text-xs text-ink-muted">{detail}</span>}
    </>
  );
  const card = 'block rounded-2xl border border-line bg-card p-5 shadow-sm';
  return to ? (
    <Link
      to={to}
      className={`${card} transition-shadow hover:shadow-md focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand-600`}
    >
      {body}
    </Link>
  ) : (
    <div className={card}>{body}</div>
  );
}
