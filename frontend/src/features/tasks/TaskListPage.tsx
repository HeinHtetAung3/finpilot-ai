import { RefreshCw } from 'lucide-react';
import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock } from '../../components/Feedback';
import {
  CurrencyDisplay,
  DataTable,
  FilterBar,
  FilterSelect,
  PageHeader,
  SearchInput,
  TableSkeleton,
  type Column,
} from '../../components/ui';
import { formatDate } from '../../lib/dates';
import { useNow } from '../../lib/useNow';
import type { StageKey, WorkTask } from '../../types/workQueue';
import { daysSince, STAGES, taskPath } from '../dashboard/stages';
import { useWorkQueue, useWorkTasks } from '../dashboard/workQueueQueries';
import { useSession } from '../session/SessionContext';

const KINDS = Object.keys(STAGES) as StageKey[];

/**
 * `/app/tasks`: every record waiting for the identity the visitor is acting as, one row each, oldest first, from
 * `/api/v1/work-queue/tasks` (the records behind the dashboard's "Waiting for you"). Each row opens the record, where
 * the action itself happens with its usual checks; nothing is decided from this list. Filters stay in the address.
 */
export function TaskListPage() {
  const { state } = useSession();
  const actorId = state.status === 'active' ? state.session.actor.id : '';
  const tasks = useWorkTasks(actorId);
  // Read the queue too: the menu shows its count, which must match this list.
  const queue = useWorkQueue(actorId);
  const now = useNow(60_000);
  const [params, setParams] = useSearchParams();
  const q = params.get('q') ?? '';
  const kindParam = params.get('kind');
  const kind = kindParam && KINDS.includes(kindParam as StageKey) ? (kindParam as StageKey) : '';
  const overdueOnly = params.get('overdue') === '1';

  if (state.status !== 'active') return null;
  const { actor } = state.session;

  const set = (key: string, value: string) => {
    const next = new URLSearchParams(params);
    if (value) next.set(key, value);
    else next.delete(key);
    setParams(next, { replace: true });
  };

  const data = tasks.data;
  const isOverdue = (t: WorkTask) => !!data && !!t.dueDate && t.dueDate < data.today;
  const term = q.trim().toLowerCase();
  const rows = (data?.tasks ?? []).filter(
    (t) =>
      (!kind || t.kind === kind) &&
      (!overdueOnly || isOverdue(t)) &&
      (!term ||
        [t.reference, t.supplier ?? '', STAGES[t.kind].title].some((s) =>
          s.toLowerCase().includes(term),
        )),
  );
  const overdueCount = data?.tasks.filter(isOverdue).length ?? 0;
  const presentKinds = KINDS.filter((k) => data?.tasks.some((t) => t.kind === k));
  const filtered = q !== '' || kind !== '' || overdueOnly;
  const asAt = tasks.dataUpdatedAt
    ? new Date(tasks.dataUpdatedAt).toLocaleTimeString('en-US', {
        hour: 'numeric',
        minute: '2-digit',
      })
    : null;

  const columns: Column<WorkTask>[] = [
    // Five columns: narrow enough for a 1024 px screen next to the sidebar (checked in e2e/layout.spec.ts).
    {
      key: 'record',
      header: 'Record and supplier',
      // The supplier under the number, so the table fits a laptop screen.
      cell: (t) => (
        <>
          <Link
            to={taskPath(t.kind, t.recordId)}
            className="block font-medium whitespace-nowrap text-link hover:underline"
          >
            {t.reference}
          </Link>
          {t.supplier && <span className="block text-xs text-ink-muted">{t.supplier}</span>}
        </>
      ),
      className: 'min-w-40',
    },
    {
      key: 'amount',
      header: 'Amount and due date',
      numeric: true,
      className: 'whitespace-nowrap',
      cell: (t) => (
        <>
          <span className="block">
            {t.amount ? (
              <CurrencyDisplay amount={t.amount.amount} currency={t.amount.currency} />
            ) : (
              <span className="text-ink-muted">No amount</span>
            )}
          </span>
          {t.dueDate && (
            <span className="block text-xs text-ink-muted">
              {isOverdue(t) && (
                <span className="mr-1.5 rounded-full bg-red-50 px-1.5 py-0.5 font-medium text-red-700 ring-1 ring-red-200 ring-inset">
                  Overdue
                </span>
              )}
              due {formatDate(t.dueDate)}
            </span>
          )}
        </>
      ),
    },
    {
      key: 'action',
      header: 'Action needed',
      className: 'min-w-40',
      cell: (t) => (
        <>
          <span className="block font-medium">{STAGES[t.kind].title}</span>
          <span className="block text-xs text-ink-muted">{STAGES[t.kind].hint}</span>
        </>
      ),
    },
    {
      key: 'waiting',
      header: 'Waiting',
      cell: (t) => {
        if (!t.since) return '—';
        const days = daysSince(t.since, now);
        return (
          <span className="whitespace-nowrap">
            <span className="block">
              {days === 0 ? 'today' : `${days} day${days === 1 ? '' : 's'}`}
            </span>
            <span className="block text-xs text-ink-muted">{formatDate(t.since)}</span>
          </span>
        );
      },
    },
    {
      key: 'next',
      header: 'Next step',
      numeric: true,
      cell: (t) => (
        <Link
          to={taskPath(t.kind, t.recordId)}
          aria-label={`${STAGES[t.kind].action}: ${t.reference}`}
          className="inline-flex rounded-lg border border-line bg-card px-3 py-1.5 text-sm font-medium text-ink hover:border-brand-300 hover:bg-page focus-visible:outline-2 focus-visible:outline-brand-600"
        >
          {STAGES[t.kind].action}
        </Link>
      ),
    },
  ];

  return (
    <div className="space-y-6">
      <PageHeader
        title="Task list"
        description={
          <span className="flex flex-wrap items-center gap-x-3 gap-y-1">
            <span>
              Every record waiting for {actor.displayName} ({actor.title}), oldest first. Open a
              record to act on it.
              {asAt && ` As at ${asAt}.`}
            </span>
            <button
              type="button"
              onClick={() => {
                void tasks.refetch();
                void queue.refetch();
              }}
              disabled={tasks.isFetching}
              className="inline-flex items-center gap-1.5 rounded-lg border border-line bg-card px-2.5 py-1 text-xs font-medium text-ink hover:bg-page focus-visible:outline-2 focus-visible:outline-brand-600 disabled:opacity-60"
            >
              <RefreshCw
                aria-hidden="true"
                className={`h-3.5 w-3.5 ${tasks.isFetching ? 'animate-spin' : ''}`}
              />
              Refresh
            </button>
          </span>
        }
      />

      <FilterBar
        label="Filter tasks"
        active={filtered}
        onClear={() => setParams(new URLSearchParams(), { replace: true })}
      >
        <SearchInput
          label="Search record, supplier or action"
          showLabel
          placeholder="Record, supplier or action"
          value={q}
          onChange={(event) => set('q', event.target.value)}
          className="min-w-56 flex-1"
        />
        <FilterSelect
          label="Action needed"
          value={kind}
          onChange={(event) => set('kind', event.target.value)}
        >
          <option value="">Any action</option>
          {presentKinds.map((k) => (
            <option key={k} value={k}>
              {STAGES[k].title}
            </option>
          ))}
        </FilterSelect>
        <button
          type="button"
          aria-pressed={overdueOnly}
          onClick={() => set('overdue', overdueOnly ? '' : '1')}
          className={`rounded-lg border px-3 py-2 text-sm font-medium focus-visible:outline-2 focus-visible:outline-brand-600 ${
            overdueOnly
              ? 'border-red-300 bg-red-50 text-red-800'
              : 'border-line bg-card text-ink hover:bg-page'
          }`}
        >
          Overdue ({overdueCount})
        </button>
      </FilterBar>

      {tasks.isPending ? (
        <TableSkeleton label="Loading your tasks…" columns={7} />
      ) : tasks.isError ? (
        <ErrorBlock error={tasks.error} onRetry={() => void tasks.refetch()} />
      ) : (
        <>
          <p className="text-sm text-ink-muted" aria-live="polite">
            {filtered
              ? `${rows.length} of ${data!.tasks.length} task${data!.tasks.length === 1 ? '' : 's'}`
              : `${rows.length} task${rows.length === 1 ? '' : 's'}`}
            {data!.truncated && ' (the oldest 200 of each kind are listed)'}
          </p>
          <DataTable
            caption="Tasks waiting for you"
            columns={columns}
            rows={rows}
            rowKey={(t) => `${t.kind}-${t.recordId}`}
            busy={tasks.isFetching}
            empty={
              filtered ? (
                <EmptyState title="No task matches these filters." />
              ) : (
                <EmptyState title="Nothing is waiting for you right now.">
                  Switch identity in the header to see the other side of the workflow.
                </EmptyState>
              )
            }
          />
        </>
      )}
    </div>
  );
}
