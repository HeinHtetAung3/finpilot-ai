import { Link } from 'react-router';

import { ErrorBlock, LoadingBlock } from '../../components/Feedback';
import { compareAmounts, formatMoney } from '../../lib/decimal';
import type { DashboardSummary } from '../../types/dashboard';
import { ACTION_LABELS, entityPath } from '../audit/auditLabels';
import { useHasRole } from '../session/roles';
import { useSession } from '../session/SessionContext';
import { useDashboardSummary, useScenarioInvoices } from './dashboardQueries';
import { scenarios } from './scenarios';

/**
 * `/app` (ui-design §4, BR-12): live figures of this workspace, the scenarios to try and the latest activity. Every
 * figure comes from the server, computed on request from the workspace's records; nothing here is a mock number.
 */
export function DashboardPage() {
  const { state } = useSession();
  const isClerk = useHasRole('AP_CLERK');
  const isApprover = useHasRole('APPROVER');
  const summary = useDashboardSummary();
  if (state.status !== 'active') return null;
  const { actor } = state.session;
  const pending = summary.data?.invoices.pendingApproval;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <p className="text-sm font-medium text-brand-700">Dashboard</p>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900">
            Welcome, {actor.displayName}
          </h1>
          <p className="mt-1 text-sm text-slate-600">
            You are acting as <strong>{actor.title}</strong>. Switch identity in the header to see
            the other side of the workflow.
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          {isApprover && (
            <Link
              to="/app/approvals"
              className="rounded-lg bg-violet-700 px-4 py-2 text-sm font-medium text-white hover:bg-violet-800"
            >
              Review approvals{pending !== undefined ? ` (${pending})` : ''}
            </Link>
          )}
          {isClerk && (
            <Link
              to="/app/invoices/new"
              className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white hover:bg-brand-800"
            >
              New invoice
            </Link>
          )}
        </div>
      </div>

      {summary.isPending ? (
        <LoadingBlock label="Loading the dashboard…" />
      ) : summary.isError ? (
        <ErrorBlock error={summary.error} onRetry={() => void summary.refetch()} />
      ) : (
        <Figures summary={summary.data} />
      )}

      <div className="grid gap-6 lg:grid-cols-2">
        <Scenarios />
        {summary.data && <RecentActivity activity={summary.data.recentActivity} />}
      </div>
    </div>
  );
}

function Figures({ summary: s }: { summary: DashboardSummary }) {
  const pendingTotals = s.totalsByCurrency.filter(
    (t) => compareAmounts(t.pendingApprovalAmount, '0') !== 0,
  );
  const readyTotals = s.totalsByCurrency.filter(
    (t) => compareAmounts(t.paymentReadyAmount, '0') !== 0,
  );
  return (
    <section aria-labelledby="figures-heading">
      <h2 id="figures-heading" className="sr-only">
        Figures
      </h2>
      <ul className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <Card
          label="Waiting for approval"
          value={s.invoices.pendingApproval}
          to="/app/approvals"
          amounts={pendingTotals.map((t) => formatMoney(t.pendingApprovalAmount, t.currency))}
        />
        <Card
          label="Open exceptions"
          value={s.openExceptions}
          to="/app/exceptions"
          note={s.openExceptions > 0 ? 'Blocking submission' : 'Nothing blocked'}
          tone={s.openExceptions > 0 ? 'warn' : undefined}
        />
        <Card
          label="Payment-ready"
          value={s.invoices.paymentReady}
          to="/app/invoices?status=PAYMENT_READY"
          amounts={readyTotals.map((t) => formatMoney(t.paymentReadyAmount, t.currency))}
          note="Handed over for payment (the demo never pays)"
        />
        <Card
          label="Draft invoices"
          value={s.invoices.draft}
          to="/app/invoices?status=DRAFT"
          note={`${s.invoices.approved} approved · ${s.invoices.rejected} rejected`}
        />
      </ul>
      <p className="mt-2 text-xs text-slate-500">
        Purchase orders: {s.purchaseOrders.open} open, {s.purchaseOrders.received} received,{' '}
        {s.purchaseOrders.draft} draft ·{' '}
        <Link to="/app/purchase-orders" className="text-brand-800 hover:underline">
          view
        </Link>
        . Amounts are shown per currency and never added across currencies.
      </p>
    </section>
  );
}

function Card({
  label,
  value,
  to,
  amounts,
  note,
  tone,
}: {
  label: string;
  value: number;
  to: string;
  amounts?: string[];
  note?: string;
  tone?: 'warn';
}) {
  return (
    <li>
      <Link
        to={to}
        className={`block h-full rounded-xl border bg-white p-4 shadow-sm hover:border-brand-400 ${
          tone === 'warn' ? 'border-amber-300' : 'border-slate-200'
        }`}
      >
        <span className="block text-sm text-slate-600">{label}</span>
        <span className="mt-1 block text-3xl font-semibold text-slate-900 tabular-nums">
          {value}
        </span>
        {amounts && amounts.length > 0 && (
          <span className="mt-1 block text-sm text-slate-700 tabular-nums">
            {amounts.join(' · ')}
          </span>
        )}
        {note && <span className="mt-1 block text-xs text-slate-500">{note}</span>}
      </Link>
    </li>
  );
}

function Scenarios() {
  const invoices = useScenarioInvoices();
  const items = invoices.data ? scenarios(invoices.data.items) : undefined;
  const done = items?.filter((s) => s.done).length ?? 0;
  const trackable = items?.filter((s) => s.done !== undefined).length ?? 0;

  return (
    <section
      aria-labelledby="scenarios-heading"
      className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm"
    >
      <div className="flex items-baseline justify-between gap-3">
        <h2 id="scenarios-heading" className="font-semibold text-slate-900">
          Try these scenarios
        </h2>
        {items && (
          <span className="text-xs text-slate-500">
            {done} of {trackable} done
          </span>
        )}
      </div>
      {invoices.isPending ? (
        <LoadingBlock label="Loading scenarios…" />
      ) : invoices.isError ? (
        <ErrorBlock error={invoices.error} onRetry={() => void invoices.refetch()} />
      ) : (
        <ol className="mt-3 space-y-3" aria-label="Scenarios">
          {items?.map((s) => (
            <li key={s.id} className="flex gap-3 text-sm">
              <span
                aria-hidden="true"
                className={`mt-0.5 flex h-5 w-5 shrink-0 items-center justify-center rounded-full border text-xs ${
                  s.done
                    ? 'border-emerald-600 bg-emerald-600 text-white'
                    : 'border-slate-300 text-transparent'
                }`}
              >
                ✓
              </span>
              <div>
                <p className="font-medium text-slate-900">
                  {s.to ? (
                    <Link to={s.to} className="hover:underline">
                      {s.title}
                    </Link>
                  ) : (
                    s.title
                  )}
                  {s.done && (
                    <span className="ml-2 text-xs font-normal text-emerald-700">Done</span>
                  )}
                  <span className="ml-2 text-xs font-normal text-slate-500">{s.as}</span>
                </p>
                <p className="text-slate-600">{s.description}</p>
                {!s.to && (
                  <p className="text-xs text-amber-800">
                    Its record was discarded. Reset the workspace in Settings to try it again.
                  </p>
                )}
              </div>
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}

function RecentActivity({ activity }: { activity: DashboardSummary['recentActivity'] }) {
  return (
    <section
      aria-labelledby="activity-heading"
      className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm"
    >
      <div className="flex items-baseline justify-between gap-3">
        <h2 id="activity-heading" className="font-semibold text-slate-900">
          Recent activity
        </h2>
        <Link to="/app/audit" className="text-sm font-medium text-brand-700 hover:underline">
          Full audit history
        </Link>
      </div>
      {activity.length === 0 ? (
        <p className="mt-3 text-sm text-slate-600">Nothing has happened yet.</p>
      ) : (
        <ol className="mt-3 space-y-3 text-sm" aria-label="Recent activity">
          {activity.map((a, i) => {
            const path = entityPath(a.entityType, a.entityId, a.action);
            return (
              <li key={`${a.occurredAt}-${i}`}>
                <p>
                  <span className="font-medium text-slate-900">
                    {ACTION_LABELS[a.action] ?? a.action}
                  </span>
                  {a.entityLabel && (
                    <>
                      {' · '}
                      {path ? (
                        <Link to={path} className="text-brand-800 hover:underline">
                          {a.entityLabel}
                        </Link>
                      ) : (
                        a.entityLabel
                      )}
                    </>
                  )}
                </p>
                <p className="text-xs text-slate-500">
                  {a.actorDisplayName} ·{' '}
                  <time dateTime={a.occurredAt}>{new Date(a.occurredAt).toLocaleString()}</time>
                </p>
              </li>
            );
          })}
        </ol>
      )}
    </section>
  );
}
