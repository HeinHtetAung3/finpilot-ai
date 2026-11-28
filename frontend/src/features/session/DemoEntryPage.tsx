import {
  ArrowRight,
  BadgeCheck,
  CircleCheck,
  FileText,
  GitCompareArrows,
  History,
  type LucideIcon,
  ScanText,
} from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router';

import { ApiError } from '../../lib/apiClient';
import { useSession } from './SessionContext';

const FEATURES: { title: string; text: string; Icon: LucideIcon }[] = [
  {
    title: 'Document reading',
    text: 'Read a sample invoice, check every field and confirm it as a draft. A demo reader with fixed results unless AI is switched on.',
    Icon: ScanText,
  },
  {
    title: 'Three-way matching',
    text: 'Compare invoices with purchase orders and goods receipts, and see exactly why one is blocked.',
    Icon: GitCompareArrows,
  },
  {
    title: 'Maker-checker approvals',
    text: 'Submit as the AP clerk, approve as a separate approver. Self-approval is blocked by the server.',
    Icon: BadgeCheck,
  },
  {
    title: 'Full audit trail',
    text: 'Every action records who did what and when, inside your own isolated workspace.',
    Icon: History,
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
    <div className="space-y-8">
      <section className="overflow-hidden rounded-3xl bg-gradient-to-br from-brand-800 via-violet-700 to-indigo-900 px-6 py-10 text-white shadow-lg sm:px-10 sm:py-14">
        <div className="grid items-center gap-10 lg:grid-cols-[3fr_2fr]">
          <div className="space-y-5">
            <h1 className="text-3xl font-bold tracking-tight sm:text-5xl">
              Accounts payable, end to end
            </h1>
            <p className="max-w-xl text-lg text-violet-100">
              FinPilot AI is an interactive portfolio demo of an invoice workflow — purchase orders,
              goods receipts, deterministic three-way matching, exceptions and maker-checker
              approvals.
            </p>
            {state.status === 'anonymous' && state.notice && (
              <p
                role="status"
                className="max-w-xl rounded-lg bg-white/15 px-4 py-2 text-sm text-white"
              >
                {state.notice}
              </p>
            )}
            <div className="flex flex-wrap gap-3">
              {state.status === 'active' ? (
                <Link
                  to="/app"
                  className="inline-flex items-center gap-2 rounded-lg bg-white px-5 py-2.5 font-semibold text-brand-800 shadow-sm hover:bg-violet-50"
                >
                  Continue demo as {state.session.actor.displayName}
                  <ArrowRight aria-hidden="true" className="h-4 w-4" />
                </Link>
              ) : (
                <button
                  type="button"
                  onClick={onStart}
                  disabled={starting || state.status === 'loading'}
                  className="inline-flex items-center gap-2 rounded-lg bg-white px-5 py-2.5 font-semibold text-brand-800 shadow-sm hover:bg-violet-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white disabled:opacity-60"
                >
                  {starting ? 'Starting your demo…' : 'Try the demo'}
                  {!starting && <ArrowRight aria-hidden="true" className="h-4 w-4" />}
                </button>
              )}
              <a
                href="#features"
                className="rounded-lg border border-white/40 px-5 py-2.5 font-medium text-white hover:bg-white/10"
              >
                What you can try
              </a>
            </div>
            {error && (
              <p
                role="alert"
                className="rounded-lg bg-rose-50 px-4 py-2 text-sm font-medium text-rose-800"
              >
                {error}
              </p>
            )}
            <p className="text-sm text-violet-200">
              No registration. You get a private workspace with synthetic data that is deleted
              automatically after a few hours.
            </p>
          </div>
          <HeroIllustration />
        </div>
      </section>

      <section
        id="features"
        aria-label="What you can try"
        className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4"
      >
        {FEATURES.map(({ title, text, Icon }) => (
          <article
            key={title}
            className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm"
          >
            <span
              aria-hidden="true"
              className="flex h-10 w-10 items-center justify-center rounded-xl bg-brand-100 text-brand-700"
            >
              <Icon className="h-5 w-5" />
            </span>
            <h2 className="mt-3 font-semibold text-slate-900">{title}</h2>
            <p className="mt-1 text-sm text-slate-600">{text}</p>
          </article>
        ))}
      </section>
    </div>
  );
}

/** Decorative only: an invoice card that has passed matching. */
function HeroIllustration() {
  return (
    <div aria-hidden="true" className="relative mx-auto hidden w-full max-w-xs lg:block">
      <div className="rotate-3 rounded-2xl bg-white p-5 text-slate-800 shadow-2xl">
        <div className="flex items-center gap-2 text-brand-700">
          <FileText className="h-5 w-5" />
          <span className="text-sm font-bold tracking-wide uppercase">Invoice</span>
        </div>
        <div className="mt-4 space-y-2">
          <div className="h-2.5 w-3/4 rounded bg-slate-200" />
          <div className="h-2.5 w-1/2 rounded bg-slate-200" />
          <div className="h-2.5 w-2/3 rounded bg-slate-200" />
        </div>
        <div className="mt-5 flex items-center justify-between rounded-xl bg-slate-50 px-3 py-2 text-sm">
          <span className="text-slate-500">PO · receipt · invoice</span>
          <span className="font-semibold text-emerald-700">Matched</span>
        </div>
      </div>
      <span className="absolute -right-3 -bottom-4 flex h-14 w-14 items-center justify-center rounded-full bg-emerald-500 text-white shadow-xl ring-4 ring-white/30">
        <CircleCheck className="h-8 w-8" />
      </span>
    </div>
  );
}
