import {
  BadgeCheck,
  Bot,
  Clock,
  FilePlus2,
  FileText,
  History,
  type LucideIcon,
  ScanText,
  ShoppingCart,
  TriangleAlert,
  Wallet,
} from 'lucide-react';
import { Link, useSearchParams } from 'react-router';

import { ErrorBlock, LoadingBlock } from '../../components/Feedback';
import {
  ActivityTimeline,
  CardSkeleton,
  CurrencyDisplay,
  PageHeader,
  type TimelineItem,
} from '../../components/ui';
import { formatDate } from '../../lib/dates';
import { compareAmounts, formatMoney } from '../../lib/decimal';
import type { DashboardSummary } from '../../types/dashboard';
import { ACTION_LABELS, entityPath } from '../audit/auditLabels';
import { useHasRole } from '../session/roles';
import { useSession } from '../session/SessionContext';
import { BarChart, Donut } from './charts';
import { useDashboardSummary, useScenarioInvoices } from './dashboardQueries';
import { DEFAULT_PERIOD, isPeriodKey, PERIODS, type PeriodKey, periodQuery } from './period';
import { scenarios } from './scenarios';

/**
 * `/app` (ui-design §4, §12.4 screen 2, BR-12): live figures and charts of this workspace, the scenarios to try, quick
 * actions for the current identity and the latest activity. Every figure comes from the server, computed on request
 * from the workspace's records; nothing here is a mock number, and there are no invented trends. Status figures are
 * "as of now"; the period (in the URL as `?period=`) changes only the invoice-date figures.
 */
export function DashboardPage() {
  const { state } = useSession();
  const [params, setParams] = useSearchParams();
  const requested = params.get('period');
  const period: PeriodKey = isPeriodKey(requested) ? requested : DEFAULT_PERIOD;
  const summary = useDashboardSummary(periodQuery(period, new Date()));
  if (state.status !== 'active') return null;
  const { actor } = state.session;

  const choose = (key: PeriodKey) =>
    setParams(key === DEFAULT_PERIOD ? {} : { period: key }, { replace: true });

  return (
    <div className="space-y-6">
      <PageHeader
        title="Finance operations dashboard"
        description={
          <>
            Welcome, {actor.displayName}. You are acting as <strong>{actor.title}</strong>; switch
            identity in the header to see the other side of the workflow.
          </>
        }
      />

      {summary.isPending ? (
        <CardSkeleton label="Loading the dashboard…" />
      ) : summary.isError ? (
        <ErrorBlock error={summary.error} onRetry={() => void summary.refetch()} />
      ) : (
        <>
          <Figures summary={summary.data} />
          <Charts
            summary={summary.data}
            period={period}
            onPeriod={choose}
            updating={summary.isPlaceholderData}
          />
        </>
      )}

      <div className="grid gap-6 lg:grid-cols-2 xl:grid-cols-3">
        <QuickActions
          pending={summary.data?.invoices.pendingApproval}
          exceptions={summary.data?.openExceptions}
        />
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
      <div className="mb-3 flex items-baseline justify-between gap-3">
        <h2 id="figures-heading" className="sr-only">
          Figures
        </h2>
        <p className="text-xs font-medium tracking-wide text-ink-muted uppercase">
          Status right now
        </p>
      </div>
      <ul className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <Card
          label="Invoices"
          value={invoiceTotal(s)}
          to="/app/invoices"
          Icon={FileText}
          iconTone="bg-brand-50 text-brand-700"
          note={`${i.draft} draft · ${i.approved} approved · ${i.rejected} rejected`}
        />
        <Card
          label="Waiting for approval"
          value={i.pendingApproval}
          to="/app/approvals"
          Icon={Clock}
          iconTone="bg-amber-50 text-amber-700"
          amounts={pendingTotals.map((t) => formatMoney(t.pendingApprovalAmount, t.currency))}
        />
        <Card
          label="Open exceptions"
          value={s.openExceptions}
          to="/app/exceptions"
          Icon={TriangleAlert}
          iconTone="bg-red-50 text-red-700"
          note={s.openExceptions > 0 ? 'Blocking submission' : 'Nothing blocked'}
          tone={s.openExceptions > 0 ? 'warn' : undefined}
        />
        <Card
          label="Payment-ready"
          value={i.paymentReady}
          to="/app/invoices?status=PAYMENT_READY"
          Icon={Wallet}
          iconTone="bg-green-50 text-green-700"
          amounts={readyTotals.map((t) => formatMoney(t.paymentReadyAmount, t.currency))}
          note="Handed over for payment (the demo never pays)"
        />
      </ul>
      <p className="mt-3 text-xs text-ink-muted">
        Purchase orders: {s.purchaseOrders.open} open, {s.purchaseOrders.received} received,{' '}
        {s.purchaseOrders.draft} draft ·{' '}
        <Link to="/app/purchase-orders" className="text-brand-700 hover:underline">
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
        className={`flex h-full flex-col rounded-2xl border bg-card p-5 shadow-sm transition hover:border-brand-300 hover:shadow-md focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand-600 ${
          tone === 'warn' ? 'border-red-200' : 'border-line'
        }`}
      >
        <span className="flex items-start justify-between gap-3">
          <span className="text-sm font-medium text-ink-muted">{label}</span>
          <span
            aria-hidden="true"
            className={`flex h-9 w-9 items-center justify-center rounded-xl ${iconTone}`}
          >
            <Icon className="h-[18px] w-[18px]" />
          </span>
        </span>
        <span className="mt-2 block text-3xl font-semibold text-ink tabular-nums">{value}</span>
        {amounts && amounts.length > 0 && (
          <span className="mt-1 block text-sm font-medium text-ink tabular-nums">
            {amounts.join(' · ')}
          </span>
        )}
        {note && <span className="mt-1 block text-xs text-ink-muted">{note}</span>}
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

function PeriodSelector({
  period,
  onPeriod,
}: {
  period: PeriodKey;
  onPeriod: (key: PeriodKey) => void;
}) {
  return (
    <div role="group" aria-label="Period" className="inline-flex rounded-lg bg-page p-0.5">
      {PERIODS.map((p) => (
        <button
          key={p.key}
          type="button"
          aria-pressed={period === p.key}
          onClick={() => onPeriod(p.key)}
          className={`rounded-md px-2.5 py-1 text-xs font-medium focus-visible:outline-2 focus-visible:outline-brand-600 ${
            period === p.key
              ? 'bg-card text-brand-700 shadow-sm ring-1 ring-line'
              : 'text-ink-muted hover:text-ink'
          }`}
        >
          {p.label}
        </button>
      ))}
    </div>
  );
}

function Charts({
  summary: s,
  period,
  onPeriod,
  updating,
}: {
  summary: DashboardSummary;
  period: PeriodKey;
  onPeriod: (key: PeriodKey) => void;
  updating: boolean;
}) {
  const weeks = s.invoiceVolume.map((w) => ({
    label: weekLabel(w.weekStart),
    value: w.invoices,
    description: `Week of ${w.weekStart}`,
  }));
  const first = weeks[0]?.label ?? '';
  const last = weeks[weeks.length - 1]?.label ?? '';
  const range = `${formatDate(s.period.from)} – ${formatDate(s.period.to)}`;
  const i = s.invoices;
  const total = invoiceTotal(s);
  return (
    <div className="grid gap-4 lg:grid-cols-[3fr_2fr]">
      <section
        aria-labelledby="volume-heading"
        aria-busy={updating || undefined}
        className="rounded-2xl border border-line bg-card p-5 shadow-sm"
      >
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h2 id="volume-heading" className="font-semibold text-ink">
              Invoice volume
            </h2>
            <p className="text-xs text-ink-muted">
              Invoices by invoice date, any status · <span data-testid="period-range">{range}</span>
            </p>
          </div>
          <PeriodSelector period={period} onPeriod={onPeriod} />
        </div>
        <dl className="mt-4 flex flex-wrap gap-x-8 gap-y-2" aria-label="This period">
          <div>
            <dt className="text-xs text-ink-muted">Invoices dated in the period</dt>
            <dd className="text-2xl font-semibold text-ink tabular-nums">
              {s.period.invoiceCount}
            </dd>
          </div>
          <div>
            <dt className="text-xs text-ink-muted">Their totals</dt>
            <dd className="text-sm font-medium text-ink">
              {s.period.totalsByCurrency.length === 0
                ? 'None'
                : s.period.totalsByCurrency.map((t, index) => (
                    <span key={t.currency}>
                      {index > 0 && ' · '}
                      <CurrencyDisplay amount={t.amount} currency={t.currency} />
                    </span>
                  ))}
            </dd>
          </div>
        </dl>
        <div className={updating ? 'opacity-60 transition-opacity' : undefined}>
          <BarChart
            bars={weeks}
            summary={`${s.period.invoiceCount} invoices dated ${range}, weeks of ${first} to ${last}.`}
          />
        </div>
      </section>
      <section
        aria-labelledby="status-heading"
        className="rounded-2xl border border-line bg-card p-5 shadow-sm"
      >
        <h2 id="status-heading" className="font-semibold text-ink">
          Invoice status
        </h2>
        <p className="mb-3 text-xs text-ink-muted">Every invoice of this workspace, right now</p>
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

interface Action {
  to: string;
  label: string;
  hint: string;
  Icon: LucideIcon;
}

/** What the current identity can do next; the server checks every one of these again. */
function QuickActions({ pending, exceptions }: { pending?: number; exceptions?: number }) {
  const isClerk = useHasRole('AP_CLERK');
  const isApprover = useHasRole('APPROVER');
  const actions: Action[] = [];
  if (isApprover) {
    actions.push({
      to: '/app/approvals',
      label: `Review approvals${pending !== undefined ? ` (${pending})` : ''}`,
      hint: 'Approve or reject submitted invoices',
      Icon: BadgeCheck,
    });
  }
  if (isClerk) {
    actions.push(
      {
        to: '/app/invoices/new',
        label: 'New invoice',
        hint: 'Enter an invoice by hand',
        Icon: FilePlus2,
      },
      {
        to: '/app/extractions',
        label: 'Read a document',
        hint: 'Turn a sample invoice into a draft',
        Icon: ScanText,
      },
      {
        to: '/app/purchase-orders/new',
        label: 'New purchase order',
        hint: 'Order from a supplier',
        Icon: ShoppingCart,
      },
      {
        to: '/app/exceptions',
        label: `Fix exceptions${exceptions !== undefined ? ` (${exceptions})` : ''}`,
        hint: 'Correct the data, then match again',
        Icon: TriangleAlert,
      },
    );
  }
  actions.push(
    { to: '/app/assistant', label: 'Open the assistant', hint: 'Ask about your data', Icon: Bot },
    { to: '/app/audit', label: 'Audit history', hint: 'Who did what, and when', Icon: History },
  );

  return (
    <section
      aria-labelledby="actions-heading"
      className="rounded-2xl border border-line bg-card p-5 shadow-sm"
    >
      <h2 id="actions-heading" className="font-semibold text-ink">
        Quick actions
      </h2>
      <ul className="mt-3 space-y-1" aria-label="Quick actions">
        {actions.map(({ to, label, hint, Icon }) => (
          <li key={to}>
            <Link
              to={to}
              className="flex items-center gap-3 rounded-xl px-2 py-2 hover:bg-page focus-visible:outline-2 focus-visible:outline-brand-600"
            >
              <span
                aria-hidden="true"
                className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-brand-50 text-brand-700"
              >
                <Icon className="h-[18px] w-[18px]" />
              </span>
              <span className="min-w-0">
                <span className="block text-sm font-medium text-ink">{label}</span>
                <span aria-hidden="true" className="block text-xs text-ink-muted">
                  {hint}
                </span>
              </span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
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
      className="rounded-2xl border border-line bg-card p-5 shadow-sm"
    >
      <div className="flex items-baseline justify-between gap-3">
        <h2 id="scenarios-heading" className="font-semibold text-ink">
          Try these scenarios
        </h2>
        {items && (
          <span className="text-xs text-ink-muted">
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
                    ? 'border-success bg-success text-white'
                    : 'border-slate-300 text-transparent'
                }`}
              >
                ✓
              </span>
              <div>
                <p className="font-medium text-ink">
                  {s.to ? (
                    <Link to={s.to} className="hover:underline">
                      {s.title}
                    </Link>
                  ) : (
                    s.title
                  )}
                  {s.done && <span className="ml-2 text-xs font-normal text-green-700">Done</span>}
                  <span className="ml-2 text-xs font-normal text-ink-muted">{s.as}</span>
                </p>
                <p className="text-ink-muted">{s.description}</p>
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

const TONES: Record<string, TimelineItem['tone']> = {
  INVOICE_APPROVED: 'success',
  INVOICE_PAYMENT_READY: 'success',
  AI_EXTRACTION_CONFIRMED: 'success',
  INVOICE_REJECTED: 'danger',
  INVOICE_SUBMISSION_BLOCKED: 'warning',
  EXCEPTION_NOTE_ADDED: 'warning',
  SESSION_STARTED: 'neutral',
  ACTOR_SWITCHED: 'neutral',
  SESSION_ENDED: 'neutral',
  WORKSPACE_SEEDED: 'neutral',
  WORKSPACE_RESET: 'neutral',
};

function RecentActivity({ activity }: { activity: DashboardSummary['recentActivity'] }) {
  const items: TimelineItem[] = activity.map((a, index) => {
    const path = entityPath(a.entityType, a.entityId, a.action);
    return {
      id: `${a.occurredAt}-${index}`,
      at: a.occurredAt,
      actor: a.actorDisplayName,
      tone: TONES[a.action] ?? 'brand',
      title: (
        <>
          {ACTION_LABELS[a.action] ?? a.action}
          {a.entityLabel && (
            <>
              {' · '}
              {path ? (
                <Link to={path} className="text-brand-700 hover:underline">
                  {a.entityLabel}
                </Link>
              ) : (
                a.entityLabel
              )}
            </>
          )}
        </>
      ),
    };
  });
  return (
    <section
      aria-labelledby="activity-heading"
      className="rounded-2xl border border-line bg-card p-5 shadow-sm lg:col-span-2 xl:col-span-1"
    >
      <div className="flex items-baseline justify-between gap-3">
        <h2 id="activity-heading" className="font-semibold text-ink">
          Recent activity
        </h2>
        <Link to="/app/audit" className="text-sm font-medium text-brand-700 hover:underline">
          Full audit history
        </Link>
      </div>
      <div className="mt-4">
        {items.length === 0 ? (
          <p className="text-sm text-ink-muted">Nothing has happened yet.</p>
        ) : (
          <ActivityTimeline label="Recent activity" items={items} />
        )}
      </div>
    </section>
  );
}
