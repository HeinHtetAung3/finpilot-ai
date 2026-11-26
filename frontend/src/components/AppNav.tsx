import { NavLink } from 'react-router';

import { usePendingApprovalCount } from '../features/approvals/approvalQueries';
import { useExceptions } from '../features/exceptions/exceptionQueries';
import { useHasRole } from '../features/session/roles';

const linkClass = ({ isActive }: { isActive: boolean }) =>
  `flex items-center justify-between gap-2 rounded-lg px-3 py-2 text-sm font-medium ${
    isActive ? 'bg-teal-50 text-teal-900' : 'text-slate-700 hover:bg-slate-100 hover:text-slate-900'
  }`;

function Badge({ count, tone }: { count: number; tone: 'amber' | 'sky' }) {
  return (
    <span
      aria-hidden="true"
      className={`rounded-full px-1.5 py-0.5 text-xs tabular-nums ${
        tone === 'amber' ? 'bg-amber-100 text-amber-900' : 'bg-sky-100 text-sky-900'
      }`}
    >
      {count}
    </span>
  );
}

/**
 * The workspace navigation (ui-design §3): a sidebar on wide screens, a drawer on phones. Open exceptions and
 * pending approvals show as counts; the counts are also in the link names for screen readers.
 */
export function AppNav({ onNavigate }: { onNavigate?: () => void }) {
  const pendingApprovals = usePendingApprovalCount(useHasRole('APPROVER'));
  const openExceptions = useExceptions({ status: 'OPEN', page: 0 }).data?.page.totalElements;

  const item = (
    to: string,
    label: string,
    extra?: { end?: boolean; ariaLabel?: string; badge?: React.ReactNode },
  ) => (
    <li>
      <NavLink
        to={to}
        end={extra?.end}
        className={linkClass}
        aria-label={extra?.ariaLabel}
        onClick={onNavigate}
      >
        <span>{label}</span>
        {extra?.badge}
      </NavLink>
    </li>
  );

  return (
    <nav aria-label="Main">
      <ul className="space-y-1">
        {item('/app', 'Dashboard', { end: true })}
        {item('/app/suppliers', 'Suppliers')}
        {item('/app/purchase-orders', 'Purchase orders')}
        {item('/app/goods-receipts', 'Receipts')}
        {item('/app/invoices', 'Invoices')}
        {item('/app/extractions', 'Document readings')}
        {item('/app/exceptions', 'Exceptions', {
          ariaLabel: openExceptions ? `Exceptions, ${openExceptions} open` : undefined,
          badge: openExceptions ? <Badge count={openExceptions} tone="amber" /> : undefined,
        })}
        {item('/app/approvals', 'Approvals', {
          ariaLabel: pendingApprovals ? `Approvals, ${pendingApprovals} pending` : undefined,
          badge: pendingApprovals ? <Badge count={pendingApprovals} tone="sky" /> : undefined,
        })}
        {item('/app/assistant', 'Assistant')}
        {item('/app/audit', 'Audit')}
        {item('/app/workspace', 'Settings')}
      </ul>
    </nav>
  );
}
