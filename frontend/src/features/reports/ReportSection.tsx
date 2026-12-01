import type { ReactNode } from 'react';

/** One part of the report: a heading, a line saying what the figures cover, then its table. */
export function ReportSection({
  title,
  note,
  children,
}: {
  title: string;
  note: string;
  children: ReactNode;
}) {
  const id = `report-${title.toLowerCase().replace(/[^a-z]+/g, '-')}`;
  return (
    <section aria-labelledby={id} className="space-y-3">
      <div>
        <h2 id={id} className="font-semibold text-ink">
          {title}
        </h2>
        <p className="text-xs text-ink-muted">{note}</p>
      </div>
      {children}
    </section>
  );
}
