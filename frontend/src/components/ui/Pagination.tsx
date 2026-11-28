import { ChevronLeft, ChevronRight } from 'lucide-react';

import type { PageResponse } from '../../types/api';

const buttonClass =
  'inline-flex items-center gap-1 rounded-lg border border-line bg-card px-3 py-1.5 font-medium text-ink hover:bg-page disabled:pointer-events-none disabled:opacity-40 focus-visible:outline-2 focus-visible:outline-brand-600';

/**
 * Previous/next paging for list pages. With a `noun` it also says how many there are ("12 suppliers · page 1 of 2");
 * without one it hides itself when everything fits on one page.
 */
export function Pagination({
  page,
  onPage,
  noun,
  plural,
}: {
  page: PageResponse<unknown>['page'];
  onPage: (page: number) => void;
  noun?: string;
  plural?: string;
}) {
  const pages = Math.max(1, page.totalPages);
  if (!noun && pages <= 1) return null;
  const word = page.totalElements === 1 ? noun : (plural ?? `${noun}s`);
  return (
    <nav
      aria-label="Pagination"
      className={`flex flex-wrap items-center gap-3 text-sm ${noun ? 'justify-between' : 'justify-end'}`}
    >
      {noun && (
        <p className="text-ink-muted">
          {page.totalElements} {word} · page {page.number + 1} of {pages}
        </p>
      )}
      <div className="flex gap-2">
        <button
          type="button"
          disabled={page.number === 0}
          onClick={() => onPage(page.number - 1)}
          className={buttonClass}
        >
          <ChevronLeft aria-hidden="true" className="h-4 w-4" />
          Previous
        </button>
        <button
          type="button"
          disabled={page.number + 1 >= page.totalPages}
          onClick={() => onPage(page.number + 1)}
          className={buttonClass}
        >
          Next
          <ChevronRight aria-hidden="true" className="h-4 w-4" />
        </button>
      </div>
    </nav>
  );
}
