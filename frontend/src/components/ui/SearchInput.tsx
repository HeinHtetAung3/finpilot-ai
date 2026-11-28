import { Search } from 'lucide-react';
import { type ComponentProps, useId } from 'react';

/** A search box with its icon and a label (visually hidden unless `showLabel`). */
export function SearchInput({
  label,
  showLabel = false,
  className = '',
  id,
  ...input
}: Omit<ComponentProps<'input'>, 'type'> & { label: string; showLabel?: boolean }) {
  const generated = useId();
  const inputId = id ?? generated;
  return (
    <div className={className}>
      <label
        htmlFor={inputId}
        className={showLabel ? 'mb-1 block text-sm font-medium text-ink' : 'sr-only'}
      >
        {label}
      </label>
      <div className="relative">
        <Search
          aria-hidden="true"
          className="pointer-events-none absolute top-1/2 left-3 h-4 w-4 -translate-y-1/2 text-ink-muted"
        />
        <input
          id={inputId}
          type="search"
          {...input}
          className="w-full rounded-lg border border-line bg-card py-2 pr-3 pl-9 text-sm text-ink placeholder:text-ink-muted focus-visible:border-brand-600 focus-visible:outline-2 focus-visible:outline-brand-600/30"
        />
      </div>
    </div>
  );
}
