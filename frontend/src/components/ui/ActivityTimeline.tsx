import type { ReactNode } from 'react';

import { DateDisplay } from './DateDisplay';

export type TimelineTone = 'brand' | 'success' | 'warning' | 'danger' | 'neutral';

export interface TimelineItem {
  id: string;
  title: ReactNode;
  /** ISO-8601 instant. */
  at: string;
  actor?: string;
  detail?: ReactNode;
  tone?: TimelineTone;
}

const dots: Record<TimelineTone, string> = {
  brand: 'bg-brand-600',
  success: 'bg-success',
  warning: 'bg-warning',
  danger: 'bg-danger',
  neutral: 'bg-slate-400',
};

/** What happened, newest first, as an ordered list: who did it and when, with an optional detail line. */
export function ActivityTimeline({ label, items }: { label: string; items: TimelineItem[] }) {
  return (
    <ol aria-label={label} className="space-y-5">
      {items.map((item, index) => (
        <li key={item.id} className="relative flex gap-3">
          {index < items.length - 1 && (
            <span aria-hidden="true" className="absolute top-4 -bottom-5 left-[5px] w-px bg-line" />
          )}
          <span
            aria-hidden="true"
            className={`relative mt-1.5 h-[11px] w-[11px] shrink-0 rounded-full ring-4 ring-card ${dots[item.tone ?? 'brand']}`}
          />
          <div className="min-w-0 flex-1">
            <p className="text-sm font-medium text-ink">{item.title}</p>
            <p className="text-xs text-ink-muted">
              {item.actor && <>{item.actor} · </>}
              <DateDisplay value={item.at} mode="relative" />
            </p>
            {item.detail && <div className="mt-1 text-sm text-ink-muted">{item.detail}</div>}
          </div>
        </li>
      ))}
    </ol>
  );
}
