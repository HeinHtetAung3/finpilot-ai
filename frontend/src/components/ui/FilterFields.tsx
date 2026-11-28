import { type ComponentProps, type ReactNode, useId } from 'react';
import { Link } from 'react-router';

const fieldClass =
  'mt-1 w-full rounded-lg border border-line bg-card px-3 py-2 text-sm text-ink focus-visible:border-brand-600 focus-visible:outline-2 focus-visible:outline-brand-600/30';

/** A labelled select for a `FilterBar`; changing it usually applies the filter straight away. */
export function FilterSelect({
  label,
  className = '',
  children,
  ...select
}: ComponentProps<'select'> & { label: string; children: ReactNode }) {
  const id = useId();
  return (
    <div className={className}>
      <label htmlFor={id} className="block text-sm font-medium text-ink">
        {label}
      </label>
      <select id={id} {...select} className={fieldClass}>
        {children}
      </select>
    </div>
  );
}

/** A labelled input (dates and the like) for a `FilterBar`. */
export function FilterInput({
  label,
  className = '',
  ...input
}: ComponentProps<'input'> & { label: string }) {
  const id = useId();
  return (
    <div className={className}>
      <label htmlFor={id} className="block text-sm font-medium text-ink">
        {label}
      </label>
      <input id={id} {...input} className={fieldClass} />
    </div>
  );
}

/** The secondary button that submits a `FilterBar` ("Search", "Filter"). */
export function FilterSubmit({ children }: { children: ReactNode }) {
  return (
    <button
      type="submit"
      className="rounded-lg border border-line bg-card px-4 py-2 text-sm font-medium text-ink hover:bg-page focus-visible:outline-2 focus-visible:outline-brand-600"
    >
      {children}
    </button>
  );
}

/** The page's main action as a link ("New supplier"). */
export function PrimaryLink({ to, children }: { to: string; children: ReactNode }) {
  return (
    <Link
      to={to}
      className="inline-flex items-center gap-2 rounded-lg bg-brand-600 px-4 py-2 text-sm font-semibold text-white shadow-sm hover:bg-brand-700 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand-600"
    >
      {children}
    </Link>
  );
}
