import { useState, type FormEvent } from 'react';
import { Link, useParams } from 'react-router';

import { ErrorBlock, LoadingBlock, ReadOnlyNotice } from '../../components/Feedback';
import { StatusBadge } from '../../components/StatusBadge';
import { ApiError } from '../../lib/apiClient';
import { describeApiError } from '../../lib/problems';
import type { ApException, ApExceptionEvent } from '../../types/matching';
import { DISCREPANCY_INFO } from '../matching/discrepancyLabels';
import { useHasRole } from '../session/roles';
import { useAddExceptionNote, useException } from './exceptionQueries';

const EVENT_LABELS: Record<ApExceptionEvent['type'], string> = {
  OPENED: 'Opened',
  NOTE_ADDED: 'Note',
  ASSIGNED: 'Assigned',
  RESOLVED: 'Resolved',
};

/**
 * `/app/exceptions/:id` (ui-design §6): what is wrong, why, what to do next, its history and the investigation notes.
 * There is deliberately no "resolve" button: the way out is to correct the data and run matching again (WF-41).
 */
export function ExceptionDetailPage() {
  const { id = '' } = useParams();
  const exception = useException(id);
  const canManage = useHasRole('AP_CLERK');

  if (exception.isPending) return <LoadingBlock label="Loading exception…" />;
  if (exception.isError) {
    return (
      <div className="space-y-4">
        {exception.error instanceof ApiError && exception.error.status === 404 ? (
          <div className="py-8 text-center">
            <h1 className="text-xl font-bold text-slate-900">Exception not found</h1>
            <p className="mt-2 text-slate-600">It does not exist in your demo workspace.</p>
          </div>
        ) : (
          <ErrorBlock error={exception.error} onRetry={() => void exception.refetch()} />
        )}
        <Link to="/app/exceptions" className="font-medium text-brand-700 hover:underline">
          Back to exceptions
        </Link>
      </div>
    );
  }

  const e = exception.data;
  const info = DISCREPANCY_INFO[e.code];
  const open = e.status === 'OPEN';

  return (
    <div className="max-w-3xl space-y-6">
      <Link to="/app/exceptions" className="text-sm font-medium text-brand-700 hover:underline">
        ← Exceptions
      </Link>
      <div>
        <h1 className="flex flex-wrap items-center gap-3 text-2xl font-bold tracking-tight text-slate-900">
          {info.title}
          <StatusBadge tone={open ? 'down' : 'neutral'} label={open ? 'Open' : 'Resolved'} />
        </h1>
        <p className="mt-1 text-sm text-slate-600">
          <span className="font-mono">
            {info.rule} · {e.code}
          </span>{' '}
          on{' '}
          <Link
            to={`/app/invoices/${e.invoice.id}`}
            className="font-mono text-brand-800 hover:underline"
          >
            {e.invoice.reference ?? 'the invoice'}
          </Link>
          {e.invoiceLine !== null && `, invoice line ${e.invoiceLine}`}
          {e.poLine !== null && ` (PO line ${e.poLine})`}
        </p>
      </div>

      <section
        aria-labelledby="exception-what"
        className={`rounded-xl border p-5 text-sm ${open ? 'border-rose-200 bg-rose-50' : 'border-slate-200 bg-white'}`}
      >
        <h2 id="exception-what" className="font-semibold text-slate-900">
          {open ? 'What matching found' : 'What matching found (resolved)'}
        </h2>
        <p className="mt-2 text-slate-800">{e.message}</p>
        {(e.expected || e.actual) && (
          <p className="mt-1 text-slate-700">
            Expected <span className="font-mono">{e.expected ?? '—'}</span> · found{' '}
            <span className="font-mono">{e.actual ?? '—'}</span>
          </p>
        )}
        {open ? (
          <p className="mt-3 text-slate-700">
            <span className="font-medium">Next step:</span> {info.fix} The exception clears by
            itself when a matching run no longer finds the issue.
          </p>
        ) : (
          <p className="mt-3 text-slate-700">
            Resolved because the data was corrected: matching run {e.resolvedByRun} no longer found
            the issue.
          </p>
        )}
      </section>

      <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 rounded-2xl border border-slate-200 bg-white shadow-sm p-5 text-sm">
        <dt className="text-slate-500">Opened</dt>
        <dd>
          {new Date(e.openedAt).toLocaleString()} by matching run {e.openedByRun}
        </dd>
        <dt className="text-slate-500">Last found</dt>
        <dd>run {e.lastSeenRun}</dd>
        {e.resolvedAt && (
          <>
            <dt className="text-slate-500">Resolved</dt>
            <dd>
              {new Date(e.resolvedAt).toLocaleString()} by run {e.resolvedByRun} (data corrected)
            </dd>
          </>
        )}
        {e.previousExceptionId && (
          <>
            <dt className="text-slate-500">Recurrence</dt>
            <dd>
              The same issue was resolved before and came back ·{' '}
              <Link
                to={`/app/exceptions/${e.previousExceptionId}`}
                className="font-medium text-brand-700 hover:underline"
              >
                earlier exception
              </Link>
            </dd>
          </>
        )}
      </dl>

      <Timeline exception={e} />

      {canManage ? (
        <NoteForm key={e.events.length} exceptionId={e.id} />
      ) : (
        <ReadOnlyNotice>
          Switch to the AP Clerk or Finance Manager identity to add notes.
        </ReadOnlyNotice>
      )}
    </div>
  );
}

function Timeline({ exception }: { exception: ApException }) {
  return (
    <section aria-labelledby="exception-timeline" className="space-y-2">
      <h2 id="exception-timeline" className="font-semibold text-slate-900">
        Timeline
      </h2>
      <ol className="space-y-3 rounded-2xl border border-slate-200 bg-white shadow-sm p-4 text-sm">
        {exception.events.map((event, index) => (
          <li key={`${event.occurredAt}-${index}`} className="border-l-2 border-slate-200 pl-3">
            <p>
              <span className="font-medium text-slate-900">{EVENT_LABELS[event.type]}</span>{' '}
              <span className="text-slate-600">
                by {event.actor}
                {event.actorTitle && ` (${event.actorTitle})`}
                {event.runNumber !== null && ` · run ${event.runNumber}`} ·{' '}
                <time dateTime={event.occurredAt}>
                  {new Date(event.occurredAt).toLocaleString()}
                </time>
              </span>
            </p>
            {event.note && <p className="mt-1 whitespace-pre-line text-slate-800">{event.note}</p>}
          </li>
        ))}
      </ol>
    </section>
  );
}

function NoteForm({ exceptionId }: { exceptionId: string }) {
  const add = useAddExceptionNote(exceptionId);
  const [note, setNote] = useState('');
  const [error, setError] = useState<string>();

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    const text = note.trim();
    if (text.length < 3 || text.length > 1000) {
      setError('Write a note of 3 to 1000 characters.');
      return;
    }
    setError(undefined);
    try {
      await add.mutateAsync(text);
    } catch (e) {
      setError(describeApiError(e));
    }
  };

  return (
    <form
      onSubmit={(event) => void submit(event)}
      noValidate
      className="space-y-2 rounded-2xl border border-slate-200 bg-white shadow-sm p-4"
    >
      <label htmlFor="exception-note" className="block text-sm font-medium text-slate-800">
        Add an investigation note
      </label>
      <textarea
        id="exception-note"
        value={note}
        onChange={(event) => setNote(event.target.value)}
        rows={3}
        maxLength={1000}
        placeholder="e.g. Asked the carrier about the 4 missing pallets."
        aria-invalid={Boolean(error)}
        aria-describedby={error ? 'exception-note-error' : 'exception-note-hint'}
        className="block w-full rounded-lg border border-slate-300 px-3 py-2 text-sm aria-[invalid=true]:border-rose-500"
      />
      {error ? (
        <p id="exception-note-error" role="alert" className="text-xs font-medium text-rose-700">
          {error}
        </p>
      ) : (
        <p id="exception-note-hint" className="text-xs text-slate-500">
          Notes document the investigation; they do not change the exception.
        </p>
      )}
      <button
        type="submit"
        disabled={add.isPending}
        className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white hover:bg-brand-800 disabled:opacity-60"
      >
        {add.isPending ? 'Saving…' : 'Add note'}
      </button>
    </form>
  );
}
