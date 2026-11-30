import {
  BadgeCheck,
  ChartColumn,
  Bot,
  Building2,
  ChevronDown,
  FileText,
  GitCompareArrows,
  History,
  LayoutDashboard,
  Lightbulb,
  ListChecks,
  type LucideIcon,
  PackageCheck,
  ScanText,
  Search,
  Settings,
  ShoppingCart,
  TriangleAlert,
  Wallet,
} from 'lucide-react';
import { useId, useState } from 'react';
import { NavLink, useLocation } from 'react-router';

import { usePendingApprovalCount } from '../features/approvals/approvalQueries';
import { useWorkQueue, useWorkQueueFollowsChanges } from '../features/dashboard/workQueueQueries';
import { useExceptions } from '../features/exceptions/exceptionQueries';
import { useHasRole } from '../features/session/roles';
import { useSession } from '../features/session/SessionContext';

/**
 * How the list is shown: `drawer` (phones) always with labels; `sidebar` with labels from `lg` up and as an icon
 * rail on tablets; `rail` as icons at every width (collapsed by the visitor).
 */
export type NavVariant = 'drawer' | 'sidebar' | 'rail';

type Tone = 'amber' | 'sky';

interface Item {
  to: string;
  label: string;
  Icon: LucideIcon;
  end?: boolean;
  count?: { value: number | undefined; noun: string; tone: Tone };
}

/** A menu row that opens to show its pages, indented below it. */
interface Group {
  label: string;
  Icon: LucideIcon;
  items: Item[];
}

type Entry = Item | Group;

const isGroup = (entry: Entry): entry is Group => 'items' in entry;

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
const badgeClass: Record<NavVariant, string> = {
  drawer: 'ml-auto',
  sidebar: 'absolute -top-1 -right-1 lg:static lg:ml-auto',
  rail: 'absolute -top-1 -right-1',
};
/** A group's pages sit indented on a guide line where labels show; the icon rail keeps them in one column. */
const childListClass: Record<NavVariant, string> = {
  drawer: 'mt-1 ml-4 border-l border-white/10 pl-1.5',
  sidebar: 'lg:mt-1 lg:ml-4 lg:border-l lg:border-white/10 lg:pl-1.5',
  rail: '',
};
/** In the icon rail a thin line separates the groups, since their names are hidden. */
const groupDividerClass: Record<NavVariant, string> = {
  drawer: '',
  sidebar: 'border-t border-white/10 pt-1 lg:border-0 lg:pt-0',
  rail: 'border-t border-white/10 pt-1',
};
const toneClass: Record<Tone, string> = {
  amber: 'bg-amber-400 text-amber-950',
  sky: 'bg-sky-300 text-sky-950',
};

function CountBadge({ value, tone, className }: { value: number; tone: Tone; className: string }) {
  return (
    <span
      aria-hidden="true"
      className={`rounded-full px-1.5 py-0.5 text-xs leading-none font-semibold tabular-nums ${className} ${toneClass[tone]}`}
    >
      {value}
    </span>
  );
}

/**
 * The workspace navigation (ui-design §12.5): Dashboard and the Task list at the top, the work areas as rows that
 * open to show their pages, Settings last. What waits for the current identity, open exceptions and pending approvals
 * show as counts, which are also in the link names for screen readers; a closed group shows the total of its counts.
 * In the icon rail every link keeps its name and a tooltip.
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
  const { state } = useSession();
  useWorkQueueFollowsChanges();
  const waiting = useWorkQueue(state.status === 'active' ? state.session.actor.id : '', {
    fresh: false,
  }).data?.toDo;
  const baseId = useId();

  const entries: Entry[] = [
    { to: '/app', label: 'Dashboard', Icon: LayoutDashboard, end: true },
    {
      to: '/app/tasks',
      label: 'Task list',
      Icon: ListChecks,
      count: { value: waiting, noun: 'waiting', tone: 'sky' },
    },
    {
      label: 'Accounts Payable',
      Icon: Wallet,
      items: [
        { to: '/app/suppliers', label: 'Suppliers', Icon: Building2 },
        { to: '/app/purchase-orders', label: 'Purchase orders', Icon: ShoppingCart },
        { to: '/app/goods-receipts', label: 'Receipts', Icon: PackageCheck },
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
      Icon: Lightbulb,
      items: [
        { to: '/app/reports', label: 'Reports', Icon: ChartColumn },
        { to: '/app/assistant', label: 'Assistant', Icon: Bot },
        { to: '/app/audit', label: 'Audit', Icon: History },
      ],
    },
    { to: '/app/workspace', label: 'Settings', Icon: Settings },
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
                ? // A tinted row with an accent bar on its left edge.
                  'bg-sidebar-active/25 text-white shadow-[inset_3px_0_0_var(--color-brand-300)]'
                : 'text-sidebar-text hover:bg-sidebar-hover hover:text-white'
            }`
          }
        >
          <Icon aria-hidden="true" className="h-[18px] w-[18px] shrink-0" strokeWidth={1.8} />
          <span className={labelClass[variant]}>{label}</span>
          {shown && count && (
            <CountBadge value={shown} tone={count.tone} className={badgeClass[variant]} />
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
  const matches = (text: string) => text.toLowerCase().includes(term);
  const isCurrent = (item: Item) =>
    item.end ? location.pathname === item.to : location.pathname.startsWith(item.to);
  // A group whose own name matches keeps all its pages.
  const shownEntries = term
    ? entries
        .map((entry) =>
          isGroup(entry) && !matches(entry.label)
            ? { ...entry, items: entry.items.filter((i) => matches(i.label)) }
            : entry,
        )
        .filter((entry) => (isGroup(entry) ? entry.items.length > 0 : matches(entry.label)))
    : entries;

  const toggle = (label: string) => {
    const next = new Set(closed);
    if (!next.delete(label)) next.add(label);
    setClosed(next);
  };

  const group = (entry: Group, index: number) => {
    const id = `${baseId}-${index}`;
    // The group of the current page, and every group while filtering, stays open.
    const open =
      !labelled || term !== '' || !closed.has(entry.label) || entry.items.some(isCurrent);
    // While closed, the row carries the total of the counts it hides.
    const hidden = entry.items.filter((i) => i.count?.value);
    const total = hidden.reduce((sum, i) => sum + (i.count?.value ?? 0), 0);
    const totalTone: Tone = hidden.some((i) => i.count?.tone === 'amber') ? 'amber' : 'sky';
    const Icon = entry.Icon;
    return (
      <li key={entry.label} className={groupDividerClass[variant]}>
        {labelled ? (
          <button
            type="button"
            id={id}
            aria-expanded={open}
            aria-controls={`${id}-items`}
            onClick={() => toggle(entry.label)}
            className={`w-full items-center gap-3 rounded-lg px-3 py-2 text-sm font-medium text-sidebar-text transition-colors hover:bg-sidebar-hover hover:text-white focus-visible:outline-2 focus-visible:outline-brand-300 ${
              // In the tablet rail there is nothing to open or close: hidden, not just invisible.
              variant === 'sidebar' ? 'hidden lg:flex' : 'flex'
            }`}
          >
            <Icon aria-hidden="true" className="h-[18px] w-[18px] shrink-0" strokeWidth={1.8} />
            <span>{entry.label}</span>
            {!open && total > 0 && (
              <CountBadge value={total} tone={totalTone} className="ml-auto" />
            )}
            <ChevronDown
              aria-hidden="true"
              className={`h-4 w-4 shrink-0 text-sidebar-muted transition-transform ${
                !open && total > 0 ? '' : 'ml-auto'
              } ${open ? '' : '-rotate-90'}`}
            />
          </button>
        ) : (
          <span id={id} className="sr-only">
            {entry.label}
          </span>
        )}
        <ul
          id={`${id}-items`}
          aria-labelledby={id}
          // A closed group hides its links only where labels show; the tablet rail keeps every icon.
          className={`space-y-1 ${childListClass[variant]} ${
            open ? '' : variant === 'sidebar' ? 'lg:hidden' : 'hidden'
          }`}
        >
          {entry.items.map(link)}
        </ul>
      </li>
    );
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
      {labelled && (
        <p
          aria-hidden="true"
          className={`mb-2 px-3 text-[11px] font-semibold tracking-wider text-sidebar-muted uppercase ${
            variant === 'sidebar' ? 'hidden lg:block' : ''
          }`}
        >
          Workspace
        </p>
      )}
      {shownEntries.length === 0 ? (
        <p className="px-3 text-sm text-sidebar-muted">No menu item matches “{query.trim()}”.</p>
      ) : (
        <ul className="space-y-1">
          {shownEntries.map((entry, index) => (isGroup(entry) ? group(entry, index) : link(entry)))}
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
