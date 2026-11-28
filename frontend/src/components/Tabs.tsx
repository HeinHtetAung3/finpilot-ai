import { useId, useRef, type KeyboardEvent, type ReactNode } from 'react';

export interface TabItem<K extends string> {
  key: K;
  label: string;
  /** Optional small count after the label, e.g. open exceptions. */
  count?: number;
  /** What the count counts, read after the number: "open" (default), "pending", … */
  countLabel?: string;
}

/**
 * WAI-ARIA tabs with manual activation: arrow keys, Home and End move between tabs, Enter or click selects. The
 * caller owns the selected key (e.g. in the URL) and renders only the active panel inside {@link TabPanel}.
 */
export function Tabs<K extends string>({
  label,
  items,
  selected,
  onSelect,
  children,
}: {
  label: string;
  items: TabItem<K>[];
  selected: K;
  onSelect: (key: K) => void;
  children: (panel: { id: string; labelledBy: string }) => ReactNode;
}) {
  const base = useId();
  const refs = useRef<(HTMLButtonElement | null)[]>([]);
  const tabId = (key: K) => `${base}-tab-${key}`;
  const panelId = `${base}-panel`;

  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    const index = items.findIndex((i) => i.key === selected);
    const next =
      event.key === 'ArrowRight'
        ? (index + 1) % items.length
        : event.key === 'ArrowLeft'
          ? (index - 1 + items.length) % items.length
          : event.key === 'Home'
            ? 0
            : event.key === 'End'
              ? items.length - 1
              : -1;
    if (next < 0) return;
    event.preventDefault();
    onSelect(items[next].key);
    refs.current[next]?.focus();
  };

  return (
    <div>
      <div
        role="tablist"
        aria-label={label}
        onKeyDown={onKeyDown}
        className="flex gap-1 overflow-x-auto border-b border-slate-200"
      >
        {items.map((item, index) => {
          const active = item.key === selected;
          return (
            <button
              key={item.key}
              ref={(el) => {
                refs.current[index] = el;
              }}
              id={tabId(item.key)}
              type="button"
              role="tab"
              aria-selected={active}
              aria-controls={panelId}
              tabIndex={active ? 0 : -1}
              onClick={() => onSelect(item.key)}
              className={`-mb-px shrink-0 border-b-2 px-3 py-2 text-sm font-medium whitespace-nowrap transition-colors ${
                active
                  ? 'border-brand-600 text-brand-700'
                  : 'border-transparent text-slate-500 hover:border-slate-300 hover:text-slate-800'
              }`}
            >
              {item.label}
              {item.count !== undefined && item.count > 0 && (
                <>
                  {/* One hidden phrase for the name ("Exceptions, 1 open"): spaces at the edges of
                      separate hidden spans are dropped when the name is computed. */}
                  <span className="sr-only">{`, ${item.count} ${item.countLabel ?? 'open'}`}</span>
                  <span
                    aria-hidden="true"
                    className="ml-1.5 rounded-full bg-red-100 px-1.5 py-0.5 text-xs text-red-800"
                  >
                    {item.count}
                  </span>
                </>
              )}
            </button>
          );
        })}
      </div>
      <div className="pt-5">{children({ id: panelId, labelledBy: tabId(selected) })}</div>
    </div>
  );
}

export function TabPanel({
  panel,
  children,
}: {
  panel: { id: string; labelledBy: string };
  children: ReactNode;
}) {
  return (
    <div role="tabpanel" id={panel.id} aria-labelledby={panel.labelledBy} tabIndex={0}>
      {children}
    </div>
  );
}
