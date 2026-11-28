import type { FormEvent, ReactNode } from 'react';

/**
 * The search and filter controls above a list, as one search landmark. With `onClear` a "Clear filters" button
 * appears while any filter is set (`active`).
 */
export function FilterBar({
  label,
  children,
  onSubmit,
  onClear,
  active = false,
}: {
  label: string;
  children: ReactNode;
  onSubmit?: () => void;
  onClear?: () => void;
  active?: boolean;
}) {
  const submit = (event: FormEvent) => {
    event.preventDefault();
    onSubmit?.();
  };
  return (
    <form
      role="search"
      aria-label={label}
      onSubmit={submit}
      className="flex flex-wrap items-end gap-3 rounded-2xl border border-line bg-card p-4 shadow-sm"
    >
      {children}
      {onClear && active && (
        <button
          type="button"
          onClick={onClear}
          className="rounded-lg px-3 py-2 text-sm font-medium text-brand-700 hover:bg-brand-50 focus-visible:outline-2 focus-visible:outline-brand-600"
        >
          Clear filters
        </button>
      )}
    </form>
  );
}
