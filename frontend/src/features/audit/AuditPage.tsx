import { List, Rows3 } from 'lucide-react';
import type { ReactNode } from 'react';
import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock } from '../../components/Feedback';
import {
  ActivityTimeline,
  type Column,
  DataTable,
  DateDisplay,
  FilterBar,
  FilterInput,
  FilterSelect,
  PageHeader,
  Pagination,
  TableSkeleton,
  type TimelineItem,
} from '../../components/ui';
import type { AuditEvent } from '../../types/audit';
import { useSession } from '../session/SessionContext';
import { ACTION_LABELS, actorText, ENTITY_LABELS, entityLink } from './auditLabels';
import { useAuditEvents } from './auditQueries';

const FILTERS = ['entityType', 'action', 'actorId', 'from', 'to', 'entityId'] as const;
type View = 'timeline' | 'table';

/**
 * `/app/audit` (ui-design §4, BR-10): everything that happened in this workspace, newest first. Filters and page live
 * in the URL. Read-only for every identity: audit events cannot be changed or deleted.
 */
export function AuditPage() {
  const [params, setParams] = useSearchParams();
  const { state } = useSession();
  const value = (name: (typeof FILTERS)[number]) => params.get(name) ?? '';
  const page = Math.max(0, Number(params.get('page') ?? 0) || 0);
  const events = useAuditEvents({
    entityType: value('entityType') || undefined,
    entityId: value('entityId') || undefined,
    action: value('action') || undefined,
    actorId: value('actorId') || undefined,
    fromDay: value('from') || undefined,
    toDay: value('to') || undefined,
    page,
  });
  const data = events.data;
  const actors = state.status === 'active' ? state.session.availableActors : [];
  const filtered = FILTERS.some((name) => value(name) !== '');
  const view: View = params.get('view') === 'table' ? 'table' : 'timeline';

  const update = (name: (typeof FILTERS)[number] | 'page', next: string | number) => {
    const merged = new URLSearchParams(params);
    if (next === '' || next === 0) merged.delete(name);
    else merged.set(name, String(next));
    if (name !== 'page') merged.delete('page');
    setParams(merged);
  };

  // The view is a reading preference: it is kept when filters change or are cleared.
  const setView = (next: View) => {
    const merged = new URLSearchParams(params);
    if (next === 'table') merged.set('view', 'table');
    else merged.delete('view');
    setParams(merged, { replace: true });
  };
  const clear = () => setParams(view === 'table' ? { view: 'table' } : {});

  return (
    <div className="space-y-6">
      <PageHeader
        title="Audit history"
        description="Who did what and when in this workspace, newest first. Events are written together with the change they describe and cannot be edited. They go only when the whole demo workspace is reset or expires."
      />

      <FilterBar label="Filter audit events" onClear={clear} active={filtered}>
        <FilterSelect
          label="Record"
          className="min-w-40 flex-1"
          value={value('entityType')}
          onChange={(e) => update('entityType', e.target.value)}
        >
          <option value="">All records</option>
          {Object.entries(ENTITY_LABELS).map(([type, label]) => (
            <option key={type} value={type}>
              {label}
            </option>
          ))}
        </FilterSelect>
        <FilterSelect
          label="Action"
          className="min-w-44 flex-1"
          value={value('action')}
          onChange={(e) => update('action', e.target.value)}
        >
          <option value="">All actions</option>
          {Object.entries(ACTION_LABELS).map(([action, label]) => (
            <option key={action} value={action}>
              {label}
            </option>
          ))}
        </FilterSelect>
        <FilterSelect
          label="Identity"
          className="min-w-36 flex-1"
          value={value('actorId')}
          onChange={(e) => update('actorId', e.target.value)}
        >
          <option value="">Everyone</option>
          {actors.map((a) => (
            <option key={a.id} value={a.id}>
              {a.displayName}
            </option>
          ))}
        </FilterSelect>
        <FilterInput
          label="From day"
          type="date"
          value={value('from')}
          max={value('to') || undefined}
          onChange={(e) => update('from', e.target.value)}
        />
        <FilterInput
          label="To day"
          type="date"
          value={value('to')}
          min={value('from') || undefined}
          onChange={(e) => update('to', e.target.value)}
        />
        {value('entityId') && (
          <p className="w-full text-sm text-ink-muted">Showing one record only.</p>
        )}
      </FilterBar>

      <div className="flex justify-end">
        <div
          role="group"
          aria-label="View"
          className="inline-flex rounded-lg bg-card p-0.5 ring-1 ring-line"
        >
          <ViewButton
            current={view}
            value="timeline"
            onSelect={setView}
            icon={<List aria-hidden="true" className="h-4 w-4" />}
          >
            Timeline
          </ViewButton>
          <ViewButton
            current={view}
            value="table"
            onSelect={setView}
            icon={<Rows3 aria-hidden="true" className="h-4 w-4" />}
          >
            Table
          </ViewButton>
        </div>
      </div>

      {events.isPending ? (
        <TableSkeleton label="Loading audit history…" columns={5} />
      ) : events.isError ? (
        <ErrorBlock error={events.error} onRetry={() => void events.refetch()} />
      ) : data && data.items.length === 0 ? (
        <EmptyState title={filtered ? 'No events match your filters.' : 'No events yet.'} />
      ) : (
        data && (
          <>
            {view === 'table' ? (
              <DataTable
                caption="Audit events"
                columns={COLUMNS}
                rows={data.items}
                rowKey={(event) => event.id}
                busy={events.isFetching}
              />
            ) : (
              <div
                className="rounded-2xl border border-line bg-card p-5 shadow-sm"
                aria-busy={events.isFetching || undefined}
              >
                <ActivityTimeline label="Audit events" items={data.items.map(timelineItem)} />
              </div>
            )}
            <Pagination page={data.page} noun="event" onPage={(p) => update('page', p)} />
          </>
        )
      )}
    </div>
  );
}

function ViewButton({
  current,
  value,
  onSelect,
  icon,
  children,
}: {
  current: View;
  value: View;
  onSelect: (view: View) => void;
  icon: ReactNode;
  children: ReactNode;
}) {
  const active = current === value;
  return (
    <button
      type="button"
      aria-pressed={active}
      onClick={() => onSelect(value)}
      className={`inline-flex items-center gap-1.5 rounded-md px-3 py-1.5 text-sm font-medium focus-visible:outline-2 focus-visible:outline-brand-600 ${
        active ? 'bg-brand-600 text-white' : 'text-ink-muted hover:text-ink'
      }`}
    >
      {icon}
      {children}
    </button>
  );
}

function Subject({ event }: { event: AuditEvent }) {
  if (!event.entityLabel) return null;
  const link = entityLink(event);
  return link ? (
    <Link to={link} className="font-mono text-brand-700 hover:underline">
      {event.entityLabel}
    </Link>
  ) : (
    <span className="font-mono text-ink-muted">{event.entityLabel}</span>
  );
}

function Changes({ event }: { event: AuditEvent }) {
  const changes = Object.entries(event.changes);
  if (changes.length === 0) return null;
  return (
    <ul className="mt-1 list-inside list-disc text-xs break-words" aria-label="Changes">
      {changes.map(([field, change]) => (
        <li key={field}>
          <span className="font-mono">{field}</span>: {change.from ?? '—'} → {change.to ?? '—'}
        </li>
      ))}
    </ul>
  );
}

const TONES: Record<string, TimelineItem['tone']> = {
  INVOICE_APPROVED: 'success',
  INVOICE_PAYMENT_READY: 'success',
  AI_EXTRACTION_CONFIRMED: 'success',
  GOODS_RECEIVED: 'success',
  INVOICE_REJECTED: 'danger',
  INVOICE_SUBMISSION_BLOCKED: 'warning',
  SESSION_STARTED: 'neutral',
  ACTOR_SWITCHED: 'neutral',
  SESSION_ENDED: 'neutral',
  WORKSPACE_SEEDED: 'neutral',
  WORKSPACE_RESET: 'neutral',
};

function timelineItem(event: AuditEvent): TimelineItem {
  return {
    id: event.id,
    at: event.occurredAt,
    actor: actorText(event.actor),
    tone: TONES[event.action] ?? 'brand',
    title: (
      <>
        <span>{ACTION_LABELS[event.action] ?? event.action}</span> <Subject event={event} />
      </>
    ),
    detail: (
      <>
        <p>{event.summary}</p>
        <Changes event={event} />
      </>
    ),
  };
}

const COLUMNS: Column<AuditEvent>[] = [
  {
    key: 'when',
    header: 'When',
    className: 'whitespace-nowrap',
    cell: (event) => <DateDisplay value={event.occurredAt} />,
  },
  {
    key: 'action',
    header: 'Action',
    cell: (event) => (
      <span className="font-medium">{ACTION_LABELS[event.action] ?? event.action}</span>
    ),
  },
  { key: 'record', header: 'Record', cell: (event) => <Subject event={event} /> },
  { key: 'who', header: 'Identity', cell: (event) => actorText(event.actor) },
  {
    key: 'what',
    header: 'Summary',
    cell: (event) => (
      <>
        {event.summary}
        <Changes event={event} />
      </>
    ),
  },
];
