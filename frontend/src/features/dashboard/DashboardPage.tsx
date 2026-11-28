import { Clock, FileText, type LucideIcon, TriangleAlert, Wallet } from 'lucide-react';
import { Link } from 'react-router';

import { ErrorBlock, LoadingBlock } from '../../components/Feedback';
import { compareAmounts, formatMoney } from '../../lib/decimal';
import type { DashboardSummary } from '../../types/dashboard';
import { ACTION_LABELS, entityPath } from '../audit/auditLabels';
import { useHasRole } from '../session/roles';
import { useSession } from '../session/SessionContext';
import { BarChart, Donut } from './charts';
import { useDashboardSummary, useScenarioInvoices } from './dashboardQueries';
import { scenarios } from './scenarios';

/**
 * `/app` (ui-design §4, BR-12): live figures and charts of this workspace, the scenarios to try and the latest
 * activity. Every figure comes from the server, computed on request from the workspace's records; nothing here is a
 * mock number, and there are no invented trends.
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
          <h1 className="text-2xl font-bold tracking-tight text-slate-900">
            Finance operations dashboard
          </h1>
          <p className="mt-1 text-sm text-slate-600">
            Welcome, {actor.displayName}. You are acting as <strong>{actor.title}</strong>; switch
            identity in the header to see the other side of the workflow.
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          {isApprover && (
            <Link
              to="/app/approvals"
              className="rounded-lg bg-violet-700 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-violet-800"
            >
              Review approvals{pending !== undefined ? ` (${pending})` : ''}
            </Link>
          )}
          {isClerk && (
            <Link
              to="/app/invoices/new"
              className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-brand-800"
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
        <>
          <Figures summary={summary.data} />
          <Charts summary={summary.data} />
        </>
      )}

      <div className="grid gap-6 lg:grid-cols-2">
        <Scenarios />
        {summary.data && <RecentActivity activity={summary.data.recentActivity} />}
      </div>
    </div>
  );
}

function invoiceTotal(s: DashboardSummary): number {
  const i = s.invoices;
  return i.draft + i.pendingApproval + i.approved + i.rejected + i.paymentReady;
}

function Figures({ summary: s }: { summary: DashboardSummary }) {
  const pendingTotals = s.totalsByCurrency.filter(
    (t) => compareAmounts(t.pendingApprovalAmount, '0') !== 0,
  );
  const readyTotals = s.totalsByCurrency.filter(
    (t) => compareAmounts(t.paymentReadyAmount, '0') !== 0,
  );
  const i = s.invoices;
  return (
    <section aria-labelledby="figures-heading">
      <h2 id="figures-heading" className="sr-only">
        Figures
      </h2>
      <ul className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <Card
          label="Invoices"
          value={invoiceTotal(s)}
          to="/app/invoices"
          Icon={FileText}
          iconTone="bg-brand-100 text-brand-700"
          note={`${i.draft} draft · ${i.approved} approved · ${i.rejected} rejected`}
        />
        <Card
          label="Waiting for approval"
          value={i.pendingApproval}
          to="/app/approvals"
          Icon={Clock}
          iconTone="bg-amber-100 text-amber-700"
          amounts={pendingTotals.map((t) => formatMoney(t.pendingApprovalAmount, t.currency))}
        />
        <Card
          label="Open exceptions"
          value={s.openExceptions}
          to="/app/exceptions"
          Icon={TriangleAlert}
          iconTone="bg-rose-100 text-rose-700"
          note={s.openExceptions > 0 ? 'Blocking submission' : 'Nothing blocked'}
          tone={s.openExceptions > 0 ? 'warn' : undefined}
        />
        <Card
          label="Payment-ready"
          value={i.paymentReady}
          to="/app/invoices?status=PAYMENT_READY"
          Icon={Wallet}
          iconTone="bg-emerald-100 text-emerald-700"
          amounts={readyTotals.map((t) => formatMoney(t.paymentReadyAmount, t.currency))}
          note="Handed over for payment (the demo never pays)"
        />
      </ul>
      <p className="mt-3 text-xs text-slate-500">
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
  Icon,
  iconTone,
  amounts,
  note,
  tone,
}: {
  label: string;
  value: number;
  to: string;
  Icon: LucideIcon;
  iconTone: string;
  amounts?: string[];
  note?: string;
  tone?: 'warn';
}) {
  return (
    <li>
      <Link
        to={to}
        className={`flex h-full flex-col rounded-2xl border bg-white p-5 shadow-sm transition hover:border-brand-300 hover:shadow ${
          tone === 'warn' ? 'border-rose-200' : 'border-slate-200'
        }`}
      >
        <span className="flex items-start justify-between gap-3">
          <span className="text-sm font-medium text-slate-600">{label}</span>
          <span
            aria-hidden="true"
            className={`flex h-9 w-9 items-center justify-center rounded-xl ${iconTone}`}
          >
            <Icon className="h-[18px] w-[18px]" />
          </span>
        </span>
        <span className="mt-2 block text-3xl font-bold text-slate-900 tabular-nums">{value}</span>
        {amounts && amounts.length > 0 && (
          <span className="mt-1 block text-sm font-medium text-slate-700 tabular-nums">
            {amounts.join(' · ')}
          </span>
        )}
        {note && <span className="mt-1 block text-xs text-slate-500">{note}</span>}
      </Link>
    </li>
  );
}

function weekLabel(isoDate: string): string {
  return new Date(`${isoDate}T00:00:00Z`).toLocaleDateString('en-GB', {
    day: 'numeric',
    month: 'short',
    timeZone: 'UTC',
  });
}

function Charts({ summary: s }: { summary: DashboardSummary }) {
  const weeks = s.invoiceVolume.map((w) => ({
    label: weekLabel(w.weekStart),
    value: w.invoices,
    description: `Week of ${w.weekStart}`,
  }));
  const weeklyTotal = weeks.reduce((sum, w) => sum + w.value, 0);
  const first = weeks[0]?.label ?? '';
  const last = weeks[weeks.length - 1]?.label ?? '';
  const i = s.invoices;
  const total = invoiceTotal(s);
  return (
    <div className="grid gap-4 lg:grid-cols-2">
      <section
        aria-labelledby="volume-heading"
        className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm"
      >
        <h2 id="volume-heading" className="font-semibold text-slate-900">
          Invoice volume
        </h2>
        <p className="text-xs text-slate-500">Invoices per week by invoice date, last 8 weeks</p>
        <BarChart
          bars={weeks}
          summary={`${weeklyTotal} invoices dated in the last 8 weeks, weeks of ${first} to ${last}.`}
        />
      </section>
      <section
        aria-labelledby="status-heading"
        className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm"
      >
        <h2 id="status-heading" className="font-semibold text-slate-900">
          Invoice status
        </h2>
        <p className="mb-3 text-xs text-slate-500">Every invoice of this workspace</p>
        <Donut
          centre={String(total)}
          centreLabel="Invoices"
          summary={`${total} invoices: ${i.draft} draft, ${i.pendingApproval} waiting for approval, ${i.approved} approved, ${i.paymentReady} payment-ready, ${i.rejected} rejected.`}
          slices={[
            { label: 'Draft', value: i.draft, stroke: 'stroke-slate-400', dot: 'bg-slate-400' },
            {
              label: 'Waiting for approval',
              value: i.pendingApproval,
              stroke: 'stroke-amber-400',
              dot: 'bg-amber-400',
            },
            { label: 'Approved', value: i.approved, stroke: 'stroke-sky-500', dot: 'bg-sky-500' },
            {
              label: 'Payment-ready',
              value: i.paymentReady,
              stroke: 'stroke-emerald-500',
              dot: 'bg-emerald-500',
            },
            { label: 'Rejected', value: i.rejected, stroke: 'stroke-rose-500', dot: 'bg-rose-500' },
          ]}
        />
      </section>
    </div>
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
      className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm"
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
      className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm"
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
