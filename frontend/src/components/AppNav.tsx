import {
  BadgeCheck,
  ChartColumn,
  Bot,
  Building2,
  FileText,
  GitCompareArrows,
  History,
  LayoutDashboard,
  type LucideIcon,
  PackageCheck,
  ScanText,
  Settings,
  ShoppingCart,
  TriangleAlert,
} from 'lucide-react';
import { ChevronDown, Search } from 'lucide-react';
import { useId, useState } from 'react';
import { NavLink, useLocation } from 'react-router';

import { usePendingApprovalCount } from '../features/approvals/approvalQueries';
import { useExceptions } from '../features/exceptions/exceptionQueries';
import { useHasRole } from '../features/session/roles';

/**
 * How the list is shown: `drawer` (phones) always with labels; `sidebar` with labels from `lg` up and as an icon
 * rail on tablets; `rail` as icons at every width (collapsed by the visitor).
 */
export type NavVariant = 'drawer' | 'sidebar' | 'rail';

interface Item {
  to: string;
  label: string;
  Icon: LucideIcon;
  end?: boolean;
  count?: { value: number | undefined; noun: string; tone: 'amber' | 'sky' };
}

interface Group {
  label: string;
  items: Item[];
}

/** Visually hidden in the rail, but still each link's accessible name. */
const labelClass: Record<NavVariant, string> = {
  drawer: '',
  sidebar: 'sr-only lg:not-sr-only',
  rail: 'sr-only',
};
const layoutClass: Record<NavVariant, string> = {
  drawer: 'gap-3 px-3',
  sidebar: 'justify-center px-2 lg:justify-start lg:gap-3 lg:px-3',
  rail: 'justify-center px-2',
};
const groupLabelClass: Record<NavVariant, string> = {
  drawer: 'px-3',
  sidebar: 'sr-only lg:not-sr-only lg:px-3',
  rail: 'sr-only',
};
const badgeClass: Record<NavVariant, string> = {
  drawer: 'ml-auto',
  sidebar: 'absolute -top-1 -right-1 lg:static lg:ml-auto',
  rail: 'absolute -top-1 -right-1',
};

/**
 * The workspace navigation in the groups of ui-design §12.5. Open exceptions and pending approvals show as counts,
 * which are also in the link names for screen readers. In the icon rail every link keeps its name and a tooltip.
 */
export function AppNav({
  onNavigate,
  variant = 'drawer',
}: {
  onNavigate?: () => void;
  variant?: NavVariant;
}) {
  const pendingApprovals = usePendingApprovalCount(useHasRole('APPROVER'));
  const openExceptions = useExceptions({ status: 'OPEN', page: 0 }).data?.page.totalElements;
  const baseId = useId();

  const groups: Group[] = [
    {
      label: 'Overview',
      items: [
        { to: '/app', label: 'Dashboard', Icon: LayoutDashboard, end: true },
        { to: '/app/reports', label: 'Reports', Icon: ChartColumn },
      ],
    },
    {
      label: 'Procurement',
      items: [
        { to: '/app/suppliers', label: 'Suppliers', Icon: Building2 },
        { to: '/app/purchase-orders', label: 'Purchase orders', Icon: ShoppingCart },
        { to: '/app/goods-receipts', label: 'Receipts', Icon: PackageCheck },
      ],
    },
    {
      label: 'Payables',
      items: [
        { to: '/app/invoices', label: 'Invoices', Icon: FileText },
        { to: '/app/extractions', label: 'Document readings', Icon: ScanText },
        { to: '/app/matching', label: 'Matching', Icon: GitCompareArrows },
        {
          to: '/app/exceptions',
          label: 'Exceptions',
          Icon: TriangleAlert,
          count: { value: openExceptions, noun: 'open', tone: 'amber' },
        },
        {
          to: '/app/approvals',
          label: 'Approvals',
          Icon: BadgeCheck,
          count: { value: pendingApprovals, noun: 'pending', tone: 'sky' },
        },
      ],
    },
    {
      label: 'Insight',
      items: [
        { to: '/app/assistant', label: 'Assistant', Icon: Bot },
        { to: '/app/audit', label: 'Audit', Icon: History },
      ],
    },
    { label: 'Workspace', items: [{ to: '/app/workspace', label: 'Settings', Icon: Settings }] },
  ];

  const link = ({ to, label, Icon, end, count }: Item) => {
    const shown = count?.value ? count.value : undefined;
    return (
      <li key={to}>
        <NavLink
          to={to}
          end={end}
          title={variant === 'drawer' ? undefined : label}
          aria-label={shown ? `${label}, ${shown} ${count?.noun}` : undefined}
          onClick={onNavigate}
          className={({ isActive }) =>
            `relative flex items-center rounded-lg py-2 text-sm font-medium transition-colors ${layoutClass[variant]} ${
              isActive
                ? 'bg-sidebar-active text-white shadow-sm'
                : 'text-sidebar-text hover:bg-sidebar-hover hover:text-white'
            }`
          }
        >
          <Icon aria-hidden="true" className="h-[18px] w-[18px] shrink-0" strokeWidth={1.8} />
          <span className={labelClass[variant]}>{label}</span>
          {shown && (
            <span
              aria-hidden="true"
              className={`rounded-full px-1.5 py-0.5 text-xs leading-none font-semibold tabular-nums ${badgeClass[variant]} ${
                count?.tone === 'amber' ? 'bg-amber-400 text-amber-950' : 'bg-sky-300 text-sky-950'
              }`}
            >
              {shown}
            </span>
          )}
        </NavLink>
      </li>
    );
  };

  const location = useLocation();
  const [closed, setClosed] = useClosedGroups();
  const [query, setQuery] = useState('');
  // Filtering and closing groups need the labels; the icon rail always shows every icon.
  const labelled = variant !== 'rail';
  const term = labelled ? query.trim().toLowerCase() : '';
  const isCurrent = (item: Item) =>
    item.end ? location.pathname === item.to : location.pathname.startsWith(item.to);
  const shownGroups = groups
    .map((group) => ({
      ...group,
      items: term ? group.items.filter((i) => i.label.toLowerCase().includes(term)) : group.items,
    }))
    .filter((group) => group.items.length > 0);

  const toggle = (label: string) => {
    const next = new Set(closed);
    if (!next.delete(label)) next.add(label);
    setClosed(next);
  };

  return (
    <nav aria-label="Main">
      {labelled && (
        <div className={`mb-4 ${variant === 'sidebar' ? 'hidden lg:block' : ''}`}>
          <label htmlFor={`${baseId}-filter`} className="sr-only">
            Filter menu
          </label>
          <div className="relative">
            <Search
              aria-hidden="true"
              className="pointer-events-none absolute top-1/2 left-2.5 h-4 w-4 -translate-y-1/2 text-sidebar-muted"
            />
            <input
              id={`${baseId}-filter`}
              type="search"
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Filter menu…"
              className="w-full rounded-lg border border-white/10 bg-white/5 py-1.5 pr-2 pl-8 text-sm text-white placeholder:text-sidebar-muted focus-visible:outline-2 focus-visible:outline-brand-300"
            />
          </div>
        </div>
      )}
      {shownGroups.length === 0 ? (
        <p className="px-3 text-sm text-sidebar-muted">No menu item matches “{query.trim()}”.</p>
      ) : (
        <ul className="space-y-3">
          {shownGroups.map((group, index) => {
            const id = `${baseId}-${index}`;
            // The group of the current page, and every group while filtering, stays open.
            const open =
              !labelled || term !== '' || !closed.has(group.label) || group.items.some(isCurrent);
            return (
              <li key={group.label}>
                {labelled ? (
                  <button
                    type="button"
                    id={id}
                    aria-expanded={open}
                    aria-controls={`${id}-items`}
                    onClick={() => toggle(group.label)}
                    className={`mb-1 w-full items-center justify-between rounded-md py-1 text-[11px] font-semibold tracking-wider text-sidebar-muted uppercase hover:text-white focus-visible:outline-2 focus-visible:outline-brand-300 ${
                      // In the tablet rail there is nothing to open or close: hidden, not just invisible.
                      variant === 'sidebar' ? 'hidden lg:flex lg:px-3' : 'flex px-3'
                    }`}
                  >
                    {group.label}
                    <ChevronDown
                      aria-hidden="true"
                      className={`h-3.5 w-3.5 transition-transform ${open ? '' : '-rotate-90'}`}
                    />
                  </button>
                ) : (
                  <span
                    id={id}
                    className={`mb-1 block text-[11px] font-semibold tracking-wider text-sidebar-muted uppercase ${groupLabelClass[variant]}`}
                  >
                    {group.label}
                  </span>
                )}
                <ul
                  id={`${id}-items`}
                  aria-labelledby={id}
                  // A closed group hides its links only where labels show; the tablet rail keeps every icon.
                  className={`space-y-1 ${open ? '' : variant === 'sidebar' ? 'lg:hidden' : 'hidden'}`}
                >
                  {group.items.map(link)}
                </ul>
              </li>
            );
          })}
        </ul>
      )}
    </nav>
  );
}

const CLOSED_KEY = 'finpilot.navClosedGroups';

/** Which groups the visitor closed; remembered in this browser when storage allows it. */
function useClosedGroups(): [Set<string>, (next: Set<string>) => void] {
  const [closed, setClosed] = useState<Set<string>>(() => {
    try {
      const raw = window.localStorage.getItem(CLOSED_KEY);
      return new Set(raw ? (JSON.parse(raw) as string[]) : []);
    } catch {
      return new Set();
    }
  });
  const update = (next: Set<string>) => {
    setClosed(next);
    try {
      window.localStorage.setItem(CLOSED_KEY, JSON.stringify([...next]));
    } catch {
      // Not remembered; it still applies now.
    }
  };
  return [closed, update];
}
