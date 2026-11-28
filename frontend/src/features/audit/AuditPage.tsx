import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock, LoadingBlock } from '../../components/Feedback';
import type { AuditEvent } from '../../types/audit';
import { useSession } from '../session/SessionContext';
import { ACTION_LABELS, actorText, ENTITY_LABELS, entityLink } from './auditLabels';
import { useAuditEvents } from './auditQueries';

const FILTERS = ['entityType', 'action', 'actorId', 'from', 'to', 'entityId'] as const;
const FIELD = 'mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm';
const LABEL = 'block text-sm font-medium text-slate-800';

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

  const update = (name: (typeof FILTERS)[number] | 'page', next: string | number) => {
    const merged = new URLSearchParams(params);
    if (next === '' || next === 0) merged.delete(name);
    else merged.set(name, String(next));
    if (name !== 'page') merged.delete('page');
    setParams(merged);
  };

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900">Audit history</h1>
        <p className="mt-1 text-sm text-slate-600">
          Who did what and when in this workspace, newest first. Events are written together with
          the change they describe and cannot be edited. They go only when the whole demo workspace
          is reset or expires.
        </p>
      </div>

      <div
        role="group"
        aria-label="Filters"
        className="grid gap-3 rounded-2xl border border-slate-200 bg-white shadow-sm p-4 sm:grid-cols-2 lg:grid-cols-5"
      >
        <div>
          <label htmlFor="audit-entity" className={LABEL}>
            Record
          </label>
          <select
            id="audit-entity"
            value={value('entityType')}
            onChange={(e) => update('entityType', e.target.value)}
            className={FIELD}
          >
            <option value="">All records</option>
            {Object.entries(ENTITY_LABELS).map(([type, label]) => (
              <option key={type} value={type}>
                {label}
              </option>
            ))}
          </select>
        </div>
        <div>
          <label htmlFor="audit-action" className={LABEL}>
            Action
          </label>
          <select
            id="audit-action"
            value={value('action')}
            onChange={(e) => update('action', e.target.value)}
            className={FIELD}
          >
            <option value="">All actions</option>
            {Object.entries(ACTION_LABELS).map(([action, label]) => (
              <option key={action} value={action}>
                {label}
              </option>
            ))}
          </select>
        </div>
        <div>
          <label htmlFor="audit-actor" className={LABEL}>
            Identity
          </label>
          <select
            id="audit-actor"
            value={value('actorId')}
            onChange={(e) => update('actorId', e.target.value)}
            className={FIELD}
          >
            <option value="">Everyone</option>
            {actors.map((a) => (
              <option key={a.id} value={a.id}>
                {a.displayName}
              </option>
            ))}
          </select>
        </div>
        <div>
          <label htmlFor="audit-from" className={LABEL}>
            From day
          </label>
          <input
            id="audit-from"
            type="date"
            value={value('from')}
            max={value('to') || undefined}
            onChange={(e) => update('from', e.target.value)}
            className={FIELD}
          />
        </div>
        <div>
          <label htmlFor="audit-to" className={LABEL}>
            To day
          </label>
          <input
            id="audit-to"
            type="date"
            value={value('to')}
            min={value('from') || undefined}
            onChange={(e) => update('to', e.target.value)}
            className={FIELD}
          />
        </div>
        {filtered && (
          <p className="text-sm text-slate-600 sm:col-span-2 lg:col-span-5">
            {value('entityId') && 'Showing one record only. '}
            <button
              type="button"
              onClick={() => setParams(new URLSearchParams())}
              className="font-medium text-brand-700 hover:underline"
            >
              Clear filters
            </button>
          </p>
        )}
      </div>

      {events.isPending ? (
        <LoadingBlock label="Loading audit history…" />
      ) : events.isError ? (
        <ErrorBlock error={events.error} onRetry={() => void events.refetch()} />
      ) : data && data.items.length === 0 ? (
        <EmptyState title={filtered ? 'No events match your filters.' : 'No events yet.'} />
      ) : (
        data && (
          <>
            <ol
              className="space-y-3"
              aria-label="Audit events"
              aria-busy={events.isFetching || undefined}
            >
              {data.items.map((event) => (
                <AuditItem key={event.id} event={event} />
              ))}
            </ol>
            <nav aria-label="Pagination" className="flex items-center justify-between text-sm">
              <p className="text-slate-600">
                {data.page.totalElements} event{data.page.totalElements === 1 ? '' : 's'} · page{' '}
                {data.page.number + 1} of {Math.max(1, data.page.totalPages)}
              </p>
              <div className="flex gap-2">
                <button
                  type="button"
                  disabled={page === 0}
                  onClick={() => update('page', page - 1)}
                  className="rounded-lg border border-slate-300 px-3 py-1 disabled:opacity-40"
                >
                  Previous
                </button>
                <button
                  type="button"
                  disabled={page + 1 >= data.page.totalPages}
                  onClick={() => update('page', page + 1)}
                  className="rounded-lg border border-slate-300 px-3 py-1 disabled:opacity-40"
                >
                  Next
                </button>
              </div>
            </nav>
          </>
        )
      )}
    </div>
  );
}

function AuditItem({ event }: { event: AuditEvent }) {
  const link = entityLink(event);
  const changes = Object.entries(event.changes);
  return (
    <li className="rounded-2xl border border-slate-200 bg-white shadow-sm p-4 text-sm">
      <p className="flex flex-wrap items-center gap-x-2 gap-y-1">
        <span className="font-medium text-slate-900">
          {ACTION_LABELS[event.action] ?? event.action}
        </span>
        {event.entityLabel &&
          (link ? (
            <Link to={link} className="font-mono text-brand-800 hover:underline">
              {event.entityLabel}
            </Link>
          ) : (
            <span className="font-mono text-slate-600">{event.entityLabel}</span>
          ))}
      </p>
      <p className="mt-1 text-slate-700">{event.summary}</p>
      <p className="mt-1 text-xs text-slate-500">
        {actorText(event.actor)} ·{' '}
        <time dateTime={event.occurredAt}>{new Date(event.occurredAt).toLocaleString()}</time>
      </p>
      {changes.length > 0 && (
        <ul
          className="mt-2 list-inside list-disc text-xs break-words text-slate-600"
          aria-label="Changes"
        >
          {changes.map(([field, change]) => (
            <li key={field}>
              <span className="font-mono">{field}</span>: {change.from ?? '—'} → {change.to ?? '—'}
            </li>
          ))}
        </ul>
      )}
    </li>
  );
}
