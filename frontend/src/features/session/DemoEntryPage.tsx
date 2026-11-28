import { useState } from 'react';
import { Link, useNavigate } from 'react-router';

import { ApiError } from '../../lib/apiClient';
import { useSession } from './SessionContext';

const SCENARIOS = [
  {
    title: 'Three-way matching',
    text: 'Compare invoices with purchase orders and goods receipts, and see exactly why one is blocked.',
  },
  {
    title: 'Maker-checker approvals',
    text: 'Submit as the AP clerk, approve as a separate approver. Self-approval is blocked by the server.',
  },
  {
    title: 'Full audit trail',
    text: 'Every action records who did what and when, inside your own isolated workspace.',
  },
];

function startErrorMessage(error: unknown): string {
  if (error instanceof ApiError && error.status === 429) {
    return 'Too many demos started from your network. Please try again later.';
  }
  if (error instanceof ApiError && error.status === 503) {
    return 'The demo is busy right now. Please try again in a few minutes.';
  }
  return 'The demo could not be started. Check that the backend is running and try again.';
}

/** Public landing page: explains the demo and starts (or continues) a session. */
export function DemoEntryPage() {
  const { state, start } = useSession();
  const navigate = useNavigate();
  const [starting, setStarting] = useState(false);
  const [error, setError] = useState<string>();

  const onStart = async () => {
    setStarting(true);
    setError(undefined);
    try {
      await start();
      navigate('/app');
    } catch (e) {
      setError(startErrorMessage(e));
    } finally {
      setStarting(false);
    }
  };

  return (
    <div className="mx-auto max-w-3xl space-y-10 py-6">
      <section className="space-y-4 text-center">
        <h1 className="text-3xl font-bold tracking-tight text-slate-900 sm:text-4xl">
          Accounts payable, end to end
        </h1>
        <p className="text-lg text-slate-600">
          FinPilot AI is an interactive portfolio demo of an invoice workflow — purchase orders,
          goods receipts, deterministic three-way matching, exceptions and maker-checker approvals.
        </p>
        {state.status === 'anonymous' && state.notice && (
          <p role="status" className="rounded-lg bg-slate-100 px-4 py-2 text-sm text-slate-700">
            {state.notice}
          </p>
        )}
        <div className="flex flex-wrap justify-center gap-3">
          {state.status === 'active' ? (
            <Link
              to="/app"
              className="rounded-lg bg-brand-700 px-5 py-2.5 font-medium text-white shadow-sm hover:bg-brand-800"
            >
              Continue demo as {state.session.actor.displayName}
            </Link>
          ) : (
            <button
              type="button"
              onClick={onStart}
              disabled={starting || state.status === 'loading'}
              className="rounded-lg bg-brand-700 px-5 py-2.5 font-medium text-white shadow-sm hover:bg-brand-800 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand-700 disabled:opacity-60"
            >
              {starting ? 'Starting your demo…' : 'Try the demo'}
            </button>
          )}
        </div>
        {error && (
          <p role="alert" className="text-sm font-medium text-rose-700">
            {error}
          </p>
        )}
        <p className="text-xs text-slate-500">
          No registration. You get a private workspace with synthetic data that is deleted
          automatically after a few hours.
        </p>
      </section>

      <section aria-label="What you can try" className="grid gap-4 sm:grid-cols-3">
        {SCENARIOS.map((scenario) => (
          <article
            key={scenario.title}
            className="rounded-2xl border border-slate-200 bg-white shadow-sm p-4 shadow-sm"
          >
            <h2 className="font-semibold text-slate-900">{scenario.title}</h2>
            <p className="mt-1 text-sm text-slate-600">{scenario.text}</p>
          </article>
        ))}
      </section>
    </div>
  );
}
