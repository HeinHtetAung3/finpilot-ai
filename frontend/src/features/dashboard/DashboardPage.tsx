import { useQuery } from '@tanstack/react-query';
import {
  CalendarClock,
  Inbox,
  type LucideIcon,
  RefreshCw,
  TriangleAlert,
  UserRound,
} from 'lucide-react';
import { Link } from 'react-router';

import { ErrorBlock, LoadingBlock } from '../../components/Feedback';
import {
  ActivityTimeline,
  CardSkeleton,
  CurrencyDisplay,
  PageHeader,
  TableSkeleton,
  type TimelineItem,
} from '../../components/ui';
import { apiGet } from '../../lib/apiClient';
import { formatDate } from '../../lib/dates';
import { useNow } from '../../lib/useNow';
import type { DashboardSummary } from '../../types/dashboard';
import type { CurrencyAmount, WorkQueue, WorkStage, WorkSummary } from '../../types/workQueue';
import { ACTION_LABELS, entityPath } from '../audit/auditLabels';
import { useSession } from '../session/SessionContext';
import { useDashboardSummary, useScenarioInvoices } from './dashboardQueries';
import { scenarios } from './scenarios';
import { daysSince, SECTIONS, STAGES } from './stages';

/** Read fresh on every visit and on Refresh: any change in the workspace can change it. */
function useWorkQueue(actorId: string) {
  return useQuery({
    queryKey: ['work-queue', actorId],
    queryFn: ({ signal }) => apiGet<WorkQueue>('/api/v1/work-queue', { signal }),
    staleTime: 0,
    refetchOnMount: 'always',
  });
}

/**
 * `/app` (ui-design §12.4 screen 2, redesign R4): what waits for the identity the visitor is acting as, from
 * `/api/v1/work-queue`, with one next step per kind of work; then recent activity and the scenarios to try. Every
 * figure comes from the server; the charts are on the Reports page.
 */
export function DashboardPage() {
  const { state } = useSession();
  const actorId = state.status === 'active' ? state.session.actor.id : '';
  const queue = useWorkQueue(actorId);
  const summary = useDashboardSummary();
  const now = useNow(60_000);
  if (state.status !== 'active') return null;
  const { actor } = state.session;
  const today = now.toLocaleDateString('en-US', {
    weekday: 'long',
    year: 'numeric',
    month: 'long',
    day: 'numeric',
  });
  const asAt = queue.dataUpdatedAt
    ? new Date(queue.dataUpdatedAt).toLocaleTimeString('en-US', {
        hour: 'numeric',
        minute: '2-digit',
      })
    : null;

  return (
    <div className="space-y-6">
      <PageHeader
        title="Your work"
        description={
          <span className="flex flex-wrap items-center gap-x-3 gap-y-1">
            <span>
              What is waiting for {actor.displayName} ({actor.title}) today, {today}.
              {asAt && ` As at ${asAt}.`}
            </span>
            <button
              type="button"
              onClick={() => {
                void queue.refetch();
                void summary.refetch();
              }}
              disabled={queue.isFetching}
              className="inline-flex items-center gap-1.5 rounded-lg border border-line bg-card px-2.5 py-1 text-xs font-medium text-ink hover:bg-page focus-visible:outline-2 focus-visible:outline-brand-600 disabled:opacity-60"
            >
              <RefreshCw
                aria-hidden="true"
                className={`h-3.5 w-3.5 ${queue.isFetching ? 'animate-spin' : ''}`}
              />
              Refresh
            </button>
          </span>
        }
      />

      {queue.isPending ? (
        <>
          <CardSkeleton label="Loading your work…" />
          <TableSkeleton label="Loading what is waiting…" columns={5} />
        </>
      ) : queue.isError ? (
        <ErrorBlock error={queue.error} onRetry={() => void queue.refetch()} />
      ) : (
        <>
          <Cards queue={queue.data} />
          <Waiting queue={queue.data} now={now} />
        </>
      )}

      <div className="grid gap-6 lg:grid-cols-2">
        {summary.data ? (
          <RecentActivity activity={summary.data.recentActivity} />
        ) : summary.isError ? (
          <ErrorBlock error={summary.error} onRetry={() => void summary.refetch()} />
        ) : (
          <LoadingBlock label="Loading recent activity…" />
        )}
        <Scenarios />
      </div>
    </div>
  );
}

function amounts(totals: CurrencyAmount[]) {
  return totals.map((t, index) => (
    <span key={t.currency}>
      {index > 0 && ' · '}
      <CurrencyDisplay amount={t.amount} currency={t.currency} />
    </span>
  ));
}

function Cards({ queue: q }: { queue: WorkQueue }) {
  const kinds = q.stages.length;
  return (
    <section aria-labelledby="work-figures">
      <h2 id="work-figures" className="sr-only">
        Your figures
      </h2>
      <ul className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <Card
          label="To decide or finish"
          Icon={Inbox}
          tone="bg-brand-50 text-link"
          summary={{ count: q.toDo, since: null, totalsByCurrency: [] }}
          note={
            kinds === 0
              ? 'Nothing waiting for you'
              : `${kinds} kind${kinds === 1 ? '' : 's'} of work`
          }
        />
        <Card
          label="Overdue"
          Icon={TriangleAlert}
          tone="bg-red-50 text-red-700"
          summary={q.overdue}
          note="Open invoices past their due date"
          warn={q.overdue.count > 0}
        />
        <Card
          label="Due in 7 days"
          Icon={CalendarClock}
          tone="bg-amber-50 text-amber-700"
          summary={q.dueSoon}
          note="Open invoices due by next week"
        />
        <Card
          label="With another person"
          Icon={UserRound}
          tone="bg-sky-50 text-sky-700"
          summary={q.withAnotherPerson}
          note="Approval requests someone else decides"
        />
      </ul>
    </section>
  );
}

function Card({
  label,
  Icon,
  tone,
  summary,
  note,
  warn = false,
}: {
  label: string;
  Icon: LucideIcon;
  tone: string;
  summary: WorkSummary;
  note: string;
  warn?: boolean;
}) {
  return (
    <li
      className={`rounded-2xl border bg-card p-5 shadow-sm ${warn ? 'border-red-300' : 'border-line'}`}
    >
      <div className="flex items-start justify-between gap-3">
        <span className="text-xs font-semibold tracking-wider text-ink-muted uppercase">
          {label}
        </span>
        <span
          aria-hidden="true"
          className={`flex h-9 w-9 items-center justify-center rounded-xl ${tone}`}
        >
          <Icon className="h-[18px] w-[18px]" />
        </span>
      </div>
      <p className="mt-2 text-3xl font-semibold text-ink tabular-nums">{summary.count}</p>
      {summary.totalsByCurrency.length > 0 && (
        <p className="mt-1 text-sm font-medium text-ink tabular-nums">
          {amounts(summary.totalsByCurrency)}
        </p>
      )}
      <p className="mt-1 text-xs text-ink-muted">{note}</p>
    </li>
  );
}

function Waiting({ queue: q, now }: { queue: WorkQueue; now: Date }) {
  const bySection = SECTIONS.map((section) => ({
    section,
    stages: q.stages.filter((s) => STAGES[s.key].section === section),
  })).filter((group) => group.stages.length > 0);

  return (
    <section
      aria-labelledby="waiting-heading"
      className="overflow-hidden rounded-2xl border border-line bg-card shadow-sm"
    >
      <div className="border-b border-line px-5 py-4">
        <h2 id="waiting-heading" className="font-semibold text-ink">
          Waiting for you
        </h2>
        <p className="text-xs text-ink-muted">
          Oldest first within each kind; amounts per currency, never added across currencies.
        </p>
      </div>
      {bySection.length === 0 ? (
        <p className="px-5 py-10 text-center text-sm text-ink-muted">
          Nothing is waiting for you right now. Switch identity in the header to see the other side
          of the workflow.
        </p>
      ) : (
        <div className="overflow-x-auto">
          <table className="stack-table w-full text-left text-sm">
            <caption className="sr-only">Work waiting for you, by stage</caption>
            <thead className="border-b border-line bg-page text-xs tracking-wide text-ink-muted uppercase">
              <tr>
                <th scope="col" className="px-5 py-3 font-medium">
                  Stage
                </th>
                <th scope="col" className="px-5 py-3 text-right font-medium">
                  Waiting
                </th>
                <th scope="col" className="px-5 py-3 font-medium">
                  Oldest
                </th>
                <th scope="col" className="px-5 py-3 text-right font-medium">
                  Total
                </th>
                <th scope="col" className="px-5 py-3 text-right font-medium">
                  Next step
                </th>
              </tr>
            </thead>
            {bySection.map((group) => (
              <tbody key={group.section} className="divide-y divide-line">
                <tr className="bg-page/60">
                  <th
                    scope="rowgroup"
                    colSpan={5}
                    className="px-5 py-2 text-left text-sm font-semibold text-ink"
                  >
                    {group.section}
                  </th>
                </tr>
                {group.stages.map((stage) => (
                  <StageRow key={stage.key} stage={stage} now={now} />
                ))}
              </tbody>
            ))}
          </table>
        </div>
      )}
    </section>
  );
}

function StageRow({ stage, now }: { stage: WorkStage; now: Date }) {
  const info = STAGES[stage.key];
  const days = stage.since ? daysSince(stage.since, now) : null;
  return (
    <tr>
      <td data-label="Stage" className="px-5 py-3">
        <span className="block font-medium text-ink">{info.title}</span>
        <span className="block text-xs text-ink-muted">{info.hint}</span>
      </td>
      <td data-label="Waiting" className="px-5 py-3 text-right text-ink tabular-nums">
        {stage.count}
      </td>
      <td data-label="Oldest" className="px-5 py-3 whitespace-nowrap">
        {days === null ? (
          '—'
        ) : (
          <>
            <span className="block text-ink">
              {days === 0 ? 'today' : `${days} day${days === 1 ? '' : 's'}`}
            </span>
            <span className="block text-xs text-ink-muted">since {formatDate(stage.since!)}</span>
          </>
        )}
      </td>
      <td data-label="Total" className="px-5 py-3 text-right text-ink tabular-nums">
        {stage.totalsByCurrency.length === 0 ? (
          <span className="text-ink-muted">No amount</span>
        ) : (
          amounts(stage.totalsByCurrency)
        )}
      </td>
      <td data-label="Next step" className="px-5 py-3 text-right">
        <Link
          to={info.to}
          aria-label={`${info.action}: ${info.title}`}
          className="inline-flex rounded-lg border border-line bg-card px-3 py-1.5 text-sm font-medium text-ink hover:border-brand-300 hover:bg-page focus-visible:outline-2 focus-visible:outline-brand-600"
        >
          {info.action}
        </Link>
      </td>
    </tr>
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
                <Link to={path} className="text-link hover:underline">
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
        <Link to="/app/audit" className="text-sm font-medium text-link hover:underline">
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
