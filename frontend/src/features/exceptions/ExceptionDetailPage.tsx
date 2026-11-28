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
import {
  ActivityTimeline,
  DateDisplay,
  PageHeader,
  type TimelineItem,
  useToast,
} from '../../components/ui';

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
      <PageHeader
        breadcrumbs={[
          { label: 'Exceptions', to: '/app/exceptions' },
          { label: `${e.invoice.reference ?? 'Invoice'} · ${info.title}` },
        ]}
        title={
          <span className="flex flex-wrap items-center gap-3">
            {info.title}
            <StatusBadge tone={open ? 'down' : 'neutral'} label={open ? 'Open' : 'Resolved'} />
          </span>
        }
        description={
          <>
            <span className="font-mono">
              {info.rule} · {e.code}
            </span>{' '}
            on{' '}
            <Link
              to={`/app/invoices/${e.invoice.id}`}
              className="font-mono text-brand-700 hover:underline"
            >
              {e.invoice.reference ?? 'the invoice'}
            </Link>
            {e.invoiceLine !== null && `, invoice line ${e.invoiceLine}`}
            {e.poLine !== null && ` (PO line ${e.poLine})`}
          </>
        }
      />

      <section
        aria-labelledby="exception-what"
        className={`rounded-2xl border p-5 text-sm ${open ? 'border-red-200 bg-red-50' : 'border-line bg-card'}`}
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
        {/* For an open exception the next step is the "How to clear it" panel below. */}
        {!open && (
          <p className="mt-3 text-slate-700">
            Resolved because the data was corrected: matching run {e.resolvedByRun} no longer found
            the issue.
          </p>
        )}
      </section>

      {open && <FixPanel invoiceId={e.invoice.id} fix={info.fix} canManage={canManage} />}

      <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 rounded-2xl border border-line bg-card p-5 text-sm shadow-sm">
        <dt className="text-ink-muted">Opened</dt>
        <dd>
          <DateDisplay value={e.openedAt} /> by matching run {e.openedByRun}
        </dd>
        <dt className="text-ink-muted">Last found</dt>
        <dd>run {e.lastSeenRun}</dd>
        {e.resolvedAt && (
          <>
            <dt className="text-ink-muted">Resolved</dt>
            <dd>
              <DateDisplay value={e.resolvedAt} /> by run {e.resolvedByRun} (data corrected)
            </dd>
          </>
        )}
        {e.previousExceptionId && (
          <>
            <dt className="text-ink-muted">Recurrence</dt>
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

const EVENT_TONES: Record<ApExceptionEvent['type'], TimelineItem['tone']> = {
  OPENED: 'danger',
  NOTE_ADDED: 'brand',
  ASSIGNED: 'neutral',
  RESOLVED: 'success',
};

function Timeline({ exception }: { exception: ApException }) {
  return (
    <section
      aria-labelledby="exception-timeline"
      className="space-y-4 rounded-2xl border border-line bg-card p-5 shadow-sm"
    >
      <h2 id="exception-timeline" className="font-semibold text-ink">
        Timeline
      </h2>
      <ActivityTimeline
        label="Timeline"
        items={exception.events.map((event, index) => ({
          id: `${event.occurredAt}-${index}`,
          at: event.occurredAt,
          tone: EVENT_TONES[event.type],
          actor: `${event.actor}${event.actorTitle ? ` (${event.actorTitle})` : ''}`,
          title: `${EVENT_LABELS[event.type]}${event.runNumber !== null ? ` · run ${event.runNumber}` : ''}`,
          detail: event.note ? (
            <p className="whitespace-pre-line text-ink">{event.note}</p>
          ) : undefined,
        }))}
      />
    </section>
  );
}

/**
 * The way out of an open exception (WF-41): correct the data, then run matching again. Both steps happen on the
 * invoice; this only links there. There is no button that closes the exception.
 */
function FixPanel({
  invoiceId,
  fix,
  canManage,
}: {
  invoiceId: string;
  fix: string;
  canManage: boolean;
}) {
  const step =
    'flex h-6 w-6 shrink-0 items-center justify-center rounded-full bg-brand-600 text-xs font-semibold text-white';
  const link = 'font-medium text-brand-700 hover:underline';
  return (
    <section
      aria-labelledby="exception-fix"
      className="rounded-2xl border border-line bg-card p-5 text-sm shadow-sm"
    >
      <h2 id="exception-fix" className="font-semibold text-ink">
        How to clear it
      </h2>
      <ol className="mt-3 space-y-3">
        <li className="flex gap-3">
          <span aria-hidden="true" className={step}>
            1
          </span>
          <div>
            <p className="font-medium text-ink">Correct the data</p>
            <p className="text-ink-muted">{fix}</p>
            <Link to={`/app/invoices/${invoiceId}`} className={link}>
              Open the invoice
            </Link>
          </div>
        </li>
        <li className="flex gap-3">
          <span aria-hidden="true" className={step}>
            2
          </span>
          <div>
            <p className="font-medium text-ink">Run matching again</p>
            <p className="text-ink-muted">
              The run resolves this exception by itself when it no longer finds the issue.
            </p>
            <Link to={`/app/invoices/${invoiceId}?tab=matching`} className={link}>
              Go to the invoice’s matching
            </Link>
          </div>
        </li>
      </ol>
      {!canManage && (
        <p className="mt-3 text-xs text-ink-muted">
          Correcting data and running matching need the AP Clerk or Finance Manager identity.
        </p>
      )}
    </section>
  );
}

function NoteForm({ exceptionId }: { exceptionId: string }) {
  const add = useAddExceptionNote(exceptionId);
  const toast = useToast();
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
      toast.success('Note added.');
    } catch (e) {
      setError(describeApiError(e));
    }
  };

  return (
    <form
      onSubmit={(event) => void submit(event)}
      noValidate
      className="space-y-2 rounded-2xl border border-line bg-card p-4 shadow-sm"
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
        className="rounded-lg bg-brand-600 px-4 py-2 text-sm font-semibold text-white hover:bg-brand-700 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand-600 disabled:opacity-60"
      >
        {add.isPending ? 'Saving…' : 'Add note'}
      </button>
    </form>
  );
}
