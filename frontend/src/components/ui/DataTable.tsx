import type { ReactNode } from 'react';

export interface Column<T> {
  key: string;
  header: string;
  cell: (row: T) => ReactNode;
  /** Right-aligns numbers and amounts. */
  numeric?: boolean;
  className?: string;
}

/**
 * A list table with a caption and column headers that turns into labelled cards on phones (`stack-table`: each cell
 * shows its column name). Sorting and paging stay with the page, which knows what the API supports.
 */
export function DataTable<T>({
  caption,
  columns,
  rows,
  rowKey,
  empty,
  busy = false,
  footer,
}: {
  caption: string;
  columns: Column<T>[];
  rows: T[];
  rowKey: (row: T) => string;
  empty?: ReactNode;
  busy?: boolean;
  /** A totals row under the rows, by column key; columns without a value stay empty. */
  footer?: Partial<Record<string, ReactNode>>;
}) {
  if (rows.length === 0 && empty) return <>{empty}</>;
  return (
    <div className="overflow-x-auto rounded-2xl border border-line bg-card shadow-sm">
      <table className="stack-table w-full text-left text-sm" aria-busy={busy || undefined}>
        <caption className="sr-only">{caption}</caption>
        <thead className="border-b border-line bg-page text-xs tracking-wide text-ink-muted uppercase">
          <tr>
            {columns.map((c) => (
              <th
                key={c.key}
                scope="col"
                className={`px-4 py-3 font-medium ${c.numeric ? 'text-right' : ''}`}
              >
                {c.header}
              </th>
            ))}
          </tr>
        </thead>
        <tbody className="divide-y divide-line">
          {rows.map((row) => (
            <tr key={rowKey(row)} className="hover:bg-page">
              {columns.map((c) => (
                <td
                  key={c.key}
                  data-label={c.header}
                  className={`px-4 py-3 text-ink ${c.numeric ? 'text-right tabular-nums' : ''} ${c.className ?? ''}`}
                >
                  {/* One box, so a two-line cell stays two lines in the phone card (label | value). */}
                  <div className="min-w-0">{c.cell(row)}</div>
                </td>
              ))}
            </tr>
          ))}
        </tbody>
        {footer && (
          <tfoot className="border-t-2 border-line bg-page font-semibold">
            <tr>
              {columns.map((c) => (
                <td
                  key={c.key}
                  data-label={c.header}
                  className={`px-4 py-3 text-ink ${c.numeric ? 'text-right tabular-nums' : ''}`}
                >
                  <div className="min-w-0">{footer[c.key]}</div>
                </td>
              ))}
            </tr>
          </tfoot>
        )}
      </table>
    </div>
  );
}
