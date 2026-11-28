import {
  BadgeCheck,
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
import type { ReactNode } from 'react';
import { NavLink } from 'react-router';

import { usePendingApprovalCount } from '../features/approvals/approvalQueries';
import { useExceptions } from '../features/exceptions/exceptionQueries';
import { useHasRole } from '../features/session/roles';

const linkClass = ({ isActive }: { isActive: boolean }) =>
  `flex items-center gap-3 rounded-lg px-3 py-2 text-sm font-medium transition-colors ${
    isActive
      ? 'bg-sidebar-active text-white shadow-sm'
      : 'text-slate-300 hover:bg-sidebar-hover hover:text-white'
  }`;

function Badge({ count, tone }: { count: number; tone: 'amber' | 'sky' }) {
  return (
    <span
      aria-hidden="true"
      className={`ml-auto rounded-full px-1.5 py-0.5 text-xs font-semibold tabular-nums ${
        tone === 'amber' ? 'bg-amber-400 text-amber-950' : 'bg-sky-300 text-sky-950'
      }`}
    >
      {count}
    </span>
  );
}

/**
 * The workspace navigation (ui-design §3): a navy sidebar on wide screens, the same list in a drawer on phones. Open
 * exceptions and pending approvals show as counts; the counts are also in the link names for screen readers.
 */
export function AppNav({ onNavigate }: { onNavigate?: () => void }) {
  const pendingApprovals = usePendingApprovalCount(useHasRole('APPROVER'));
  const openExceptions = useExceptions({ status: 'OPEN', page: 0 }).data?.page.totalElements;

  const item = (
    to: string,
    label: string,
    Icon: LucideIcon,
    extra?: { end?: boolean; ariaLabel?: string; badge?: ReactNode },
  ) => (
    <li>
      <NavLink
        to={to}
        end={extra?.end}
        className={linkClass}
        aria-label={extra?.ariaLabel}
        onClick={onNavigate}
      >
        <Icon aria-hidden="true" className="h-[18px] w-[18px] shrink-0" strokeWidth={1.8} />
        <span>{label}</span>
        {extra?.badge}
      </NavLink>
    </li>
  );

  return (
    <nav aria-label="Main">
      <ul className="space-y-1">
        {item('/app', 'Dashboard', LayoutDashboard, { end: true })}
        {item('/app/invoices', 'Invoices', FileText)}
        {item('/app/purchase-orders', 'Purchase orders', ShoppingCart)}
        {item('/app/goods-receipts', 'Receipts', PackageCheck)}
        {item('/app/suppliers', 'Suppliers', Building2)}
        {item('/app/matching', 'Matching', GitCompareArrows)}
        {item('/app/exceptions', 'Exceptions', TriangleAlert, {
          ariaLabel: openExceptions ? `Exceptions, ${openExceptions} open` : undefined,
          badge: openExceptions ? <Badge count={openExceptions} tone="amber" /> : undefined,
        })}
        {item('/app/approvals', 'Approvals', BadgeCheck, {
          ariaLabel: pendingApprovals ? `Approvals, ${pendingApprovals} pending` : undefined,
          badge: pendingApprovals ? <Badge count={pendingApprovals} tone="sky" /> : undefined,
        })}
        {item('/app/extractions', 'Document readings', ScanText)}
        {item('/app/assistant', 'Assistant', Bot)}
        {item('/app/audit', 'Audit', History)}
        {item('/app/workspace', 'Settings', Settings)}
      </ul>
    </nav>
  );
}
