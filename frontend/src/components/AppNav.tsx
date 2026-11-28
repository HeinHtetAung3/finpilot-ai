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
import { useId } from 'react';
import { NavLink } from 'react-router';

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

  return (
    <nav aria-label="Main">
      <ul className="space-y-4">
        {groups.map((group, index) => {
          const id = `${baseId}-${index}`;
          return (
            <li key={group.label}>
              <span
                id={id}
                className={`mb-1 block text-[11px] font-semibold tracking-wider text-sidebar-muted uppercase ${groupLabelClass[variant]}`}
              >
                {group.label}
              </span>
              <ul aria-labelledby={id} className="space-y-1">
                {group.items.map(link)}
              </ul>
            </li>
          );
        })}
      </ul>
    </nav>
  );
}
