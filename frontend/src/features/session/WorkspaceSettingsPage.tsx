import { useId, useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router';

import { ApiError } from '../../lib/apiClient';
import { formatTimeRemaining } from '../../lib/timeRemaining';
import { useNow } from '../../lib/useNow';
import { useSession } from './SessionContext';
import { useConfirm } from '../../components/ui';
import { END_DEMO } from './endDemo';
import { PageHeader } from '../../components/ui';
import { DemoLimitations, WorkspaceAiUsage } from './WorkspaceAiUsage';

const CONFIRM_WORD = 'RESET';

function resetErrorMessage(error: unknown): string {
  if (error instanceof ApiError && error.status === 429) {
    return 'You have reset this workspace several times recently. Please wait a while and try again.';
  }
  return 'The workspace could not be reset. Your current data is unchanged — please try again.';
}

/**
 * `/app/workspace`: facts about the visitor's private demo workspace, a type-to-confirm reset and "End demo".
 * The server enforces everything (confirmation word, CSRF, rate limit); this page makes the consequences clear.
 */
export function WorkspaceSettingsPage() {
  const { state, reset, end } = useSession();
  const confirm = useConfirm();
  const navigate = useNavigate();
  const now = useNow();
  const inputId = useId();
  const [confirmation, setConfirmation] = useState('');
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<{ kind: 'success' | 'error'; text: string }>();

  if (state.status !== 'active') return null;
  const { actor, workspace } = state.session;
  const confirmed = confirmation === CONFIRM_WORD;

  const onReset = async (event: FormEvent) => {
    event.preventDefault();
    if (!confirmed) return;
    setBusy(true);
    setMessage(undefined);
    try {
      await reset();
      setConfirmation('');
      setMessage({
        kind: 'success',
        text: 'Workspace reset. You are working with fresh demo data.',
      });
    } catch (error) {
      setMessage({ kind: 'error', text: resetErrorMessage(error) });
    } finally {
      setBusy(false);
    }
  };

  const onEnd = async () => {
    if (!(await confirm(END_DEMO))) return;
    try {
      await end();
      navigate('/');
    } catch {
      setMessage({ kind: 'error', text: 'The demo could not be ended. Please try again.' });
    }
  };

  return (
    <div className="max-w-3xl space-y-6">
      <PageHeader
        title="Workspace settings"
        description="Your private demo workspace contains synthetic data only and is deleted automatically."
      />

      {message && (
        <p
          role={message.kind === 'error' ? 'alert' : 'status'}
          className={`rounded-lg px-4 py-2 text-sm ${
            message.kind === 'error' ? 'bg-rose-50 text-rose-800' : 'bg-emerald-50 text-emerald-800'
          }`}
        >
          {message.text}
        </p>
      )}

      <section
        aria-labelledby="workspace-facts"
        className="rounded-2xl border border-line bg-card p-5 shadow-sm"
      >
        <h2 id="workspace-facts" className="font-semibold text-ink">
          This workspace
        </h2>
        <dl className="mt-3 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm">
          <dt className="text-ink-muted">Acting as</dt>
          <dd>
            {actor.displayName} — {actor.title}
          </dd>
          <dt className="text-ink-muted">Time remaining</dt>
          <dd>
            {formatTimeRemaining(new Date(workspace.expiresAt), now)} (until{' '}
            {new Date(workspace.expiresAt).toLocaleTimeString([], {
              hour: '2-digit',
              minute: '2-digit',
            })}
            )
          </dd>
          <dt className="text-ink-muted">Seed data version</dt>
          <dd>{workspace.seedVersion}</dd>
        </dl>
      </section>

      <WorkspaceAiUsage />

      <DemoLimitations />

      <section
        aria-labelledby="reset-heading"
        className="rounded-xl border border-amber-300 bg-amber-50 p-5"
      >
        <h2 id="reset-heading" className="font-semibold text-amber-950">
          Reset workspace
        </h2>
        <p className="mt-1 text-sm text-amber-900">
          Replaces everything in this workspace with a fresh copy of the demo data. You keep your
          current identity. Other visitors are not affected. This cannot be undone.
        </p>
        <form onSubmit={(event) => void onReset(event)} className="mt-4 space-y-3">
          <label htmlFor={inputId} className="block text-sm font-medium text-amber-950">
            Type <strong>{CONFIRM_WORD}</strong> to confirm
          </label>
          <input
            id={inputId}
            value={confirmation}
            onChange={(event) => setConfirmation(event.target.value)}
            autoComplete="off"
            spellCheck={false}
            className="w-48 rounded-lg border border-amber-400 bg-card px-3 py-1.5 text-sm focus-visible:outline-2 focus-visible:outline-amber-700"
          />
          <div>
            <button
              type="submit"
              disabled={!confirmed || busy}
              className="rounded-lg bg-warning-strong px-4 py-2 text-sm font-medium text-white hover:bg-warning-strong-hover focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-amber-700 disabled:cursor-not-allowed disabled:opacity-50"
            >
              {busy ? 'Resetting…' : 'Reset workspace'}
            </button>
          </div>
        </form>
      </section>

      <section aria-labelledby="end-heading" className="rounded-xl border border-slate-200 p-5">
        <h2 id="end-heading" className="font-semibold text-slate-900">
          End demo
        </h2>
        <p className="mt-1 text-sm text-slate-600">
          Ends your session now. The workspace is discarded and deleted shortly afterwards.
        </p>
        <button
          type="button"
          onClick={() => void onEnd()}
          className="mt-3 rounded-lg border border-slate-300 px-4 py-2 text-sm font-medium text-slate-800 hover:bg-slate-50 focus-visible:outline-2 focus-visible:outline-brand-700"
        >
          End demo
        </button>
      </section>
    </div>
  );
}
