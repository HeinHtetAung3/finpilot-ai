import {
  ArrowRight,
  BadgeCheck,
  Bot,
  CircleCheck,
  Database,
  FileText,
  GitCompareArrows,
  History,
  LayoutTemplate,
  type LucideIcon,
  PackageCheck,
  ScanText,
  Server,
  ShieldCheck,
  ShoppingCart,
  TestTubeDiagonal,
  TriangleAlert,
  Wallet,
} from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router';

import { ApiError } from '../../lib/apiClient';
import { useSession } from './SessionContext';

/** The invoice's path through the demo, in order (ui-design §12.4, screen 1). */
const WORKFLOW: { title: string; text: string; Icon: LucideIcon }[] = [
  { title: 'Purchase order', text: 'What was ordered, at what price.', Icon: ShoppingCart },
  {
    title: 'Goods receipt',
    text: 'What actually arrived, in full or in part.',
    Icon: PackageCheck,
  },
  {
    title: 'Invoice',
    text: 'What the supplier bills, typed in or read from a document.',
    Icon: FileText,
  },
  {
    title: 'Three-way matching',
    text: 'Fixed rules compare all three. Any difference opens an exception to fix.',
    Icon: GitCompareArrows,
  },
  {
    title: 'Approval',
    text: 'A second person decides; nobody approves their own work.',
    Icon: BadgeCheck,
  },
  {
    title: 'Payment-ready',
    text: 'A final status only. The demo never pays anyone.',
    Icon: Wallet,
  },
];

type Kind = 'rules' | 'ai';

/** What a visitor can try. `ai` features work without AI too, and every screen says which one answered. */
const FEATURES: { title: string; text: string; Icon: LucideIcon; kind: Kind }[] = [
  {
    title: 'Three-way matching',
    text: 'Compare invoices with purchase orders and goods receipts, line by line, and see exactly why one is blocked.',
    Icon: GitCompareArrows,
    kind: 'rules',
  },
  {
    title: 'Exceptions',
    text: 'Each difference is a named finding. Correct the data, run matching again and watch it clear.',
    Icon: TriangleAlert,
    kind: 'rules',
  },
  {
    title: 'Maker-checker approvals',
    text: 'Submit as the AP clerk, approve as a separate approver. Self-approval is refused by the server.',
    Icon: BadgeCheck,
    kind: 'rules',
  },
  {
    title: 'Full audit trail',
    text: 'Every action records who did what and when, inside your own isolated workspace.',
    Icon: History,
    kind: 'rules',
  },
  {
    title: 'Document reading',
    text: 'Read a sample invoice, check every field and confirm it as a draft. Without AI, a demo reader returns fixed results.',
    Icon: ScanText,
    kind: 'ai',
  },
  {
    title: 'Finance assistant',
    text: 'Ask about blocked invoices or pending approvals. It answers from your data and never takes actions; without AI, fixed rules answer.',
    Icon: Bot,
    kind: 'ai',
  },
];

const KIND_LABEL: Record<Kind, string> = {
  rules: 'Rule-based · always on',
  ai: 'Uses AI when enabled',
};

const STACK: { title: string; items: string; Icon: LucideIcon }[] = [
  {
    title: 'Frontend',
    items: 'React 19, TypeScript, Vite, Tailwind CSS, TanStack Query, React Hook Form with Zod',
    Icon: LayoutTemplate,
  },
  {
    title: 'Backend',
    items: 'Java 21, Spring Boot 4 as a modular monolith, Spring Security, JPA, Flyway migrations',
    Icon: Server,
  },
  {
    title: 'Data',
    items: 'PostgreSQL; money as exact decimals per currency, never added across currencies',
    Icon: Database,
  },
  {
    title: 'Security',
    items:
      'Server-side roles, maker-checker, CSRF protection, rate limits, one isolated workspace per visitor',
    Icon: ShieldCheck,
  },
  {
    title: 'Quality',
    items: 'JUnit and integration tests on a real database, Vitest, Playwright end-to-end tests',
    Icon: TestTubeDiagonal,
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
    <div className="space-y-16">
      <section
        aria-labelledby="hero-heading"
        className="overflow-hidden rounded-3xl bg-gradient-to-br from-brand-700 via-brand-600 to-sidebar px-6 py-10 text-white shadow-lg sm:px-10 sm:py-14"
      >
        <div className="grid items-center gap-10 lg:grid-cols-[3fr_2fr]">
          <div className="space-y-5">
            <p className="text-sm font-semibold tracking-wider text-white uppercase">
              Portfolio demo · Accounts payable
            </p>
            <h1 id="hero-heading" className="text-3xl font-bold tracking-tight sm:text-5xl">
              AI-Powered Finance Operations
            </h1>
            <p className="max-w-xl text-lg text-brand-50">
              An interactive invoice workflow: purchase orders, goods receipts, three-way matching,
              exceptions and maker-checker approvals, in a private workspace of your own.
            </p>
            <p className="max-w-xl rounded-xl bg-white/10 px-4 py-3 text-sm text-white ring-1 ring-white/20">
              <strong className="font-semibold">Rules and people decide; AI never approves.</strong>{' '}
              Matching and approvals follow fixed rules. AI reads documents and answers questions
              only when it is enabled; otherwise a demo reader and fixed rules stand in, and every
              screen says which one answered.
            </p>
            {state.status === 'anonymous' && state.notice && (
              <p role="status" className="max-w-xl rounded-lg bg-white/15 px-4 py-2 text-sm">
                {state.notice}
              </p>
            )}
            <div className="flex flex-wrap gap-3">
              {state.status === 'active' ? (
                <Link
                  to="/app"
                  className="inline-flex items-center gap-2 rounded-lg bg-white px-5 py-2.5 font-semibold text-brand-700 shadow-sm hover:bg-brand-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white"
                >
                  Continue demo as {state.session.actor.displayName}
                  <ArrowRight aria-hidden="true" className="h-4 w-4" />
                </Link>
              ) : (
                <button
                  type="button"
                  onClick={onStart}
                  disabled={starting || state.status === 'loading'}
                  className="inline-flex items-center gap-2 rounded-lg bg-white px-5 py-2.5 font-semibold text-brand-700 shadow-sm hover:bg-brand-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white disabled:opacity-60"
                >
                  {starting ? 'Starting your demo…' : 'Try Interactive Demo'}
                  {!starting && <ArrowRight aria-hidden="true" className="h-4 w-4" />}
                </button>
              )}
              <a
                href="#workflow"
                className="rounded-lg border border-white/40 px-5 py-2.5 font-medium text-white hover:bg-white/10 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white"
              >
                How it works
              </a>
            </div>
            {error && (
              <p
                role="alert"
                className="rounded-lg bg-red-50 px-4 py-2 text-sm font-medium text-red-800"
              >
                {error}
              </p>
            )}
            <p className="text-sm text-white">
              No registration. Synthetic data only, deleted automatically after a few hours. No real
              payments, suppliers or financial records.
            </p>
          </div>
          <HeroIllustration />
        </div>
      </section>

      <Section
        id="workflow"
        title="How an invoice moves through FinPilot"
        intro="Each step is a real screen in the demo, working on data the server keeps for your workspace."
      >
        <ol
          aria-label="The invoice workflow"
          className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3 2xl:grid-cols-6"
        >
          {WORKFLOW.map(({ title, text, Icon }, index) => (
            <li
              key={title}
              className="relative rounded-2xl border border-line bg-card p-5 shadow-sm"
            >
              <span className="flex items-center gap-3">
                <span
                  aria-hidden="true"
                  className="flex h-10 w-10 items-center justify-center rounded-xl bg-brand-50 text-link"
                >
                  <Icon className="h-5 w-5" />
                </span>
                <span className="text-xs font-semibold text-ink-muted">Step {index + 1}</span>
              </span>
              <h3 className="mt-3 font-semibold text-ink">{title}</h3>
              <p className="mt-1 text-sm text-ink-muted">{text}</p>
              {index < WORKFLOW.length - 1 && (
                <ArrowRight
                  aria-hidden="true"
                  className="absolute top-1/2 -right-3.5 z-10 hidden h-5 w-5 -translate-y-1/2 rounded-full bg-page text-brand-600 2xl:block"
                />
              )}
            </li>
          ))}
        </ol>
      </Section>

      <Section
        id="features"
        title="What you can try"
        intro="Rule-based features decide; AI features only suggest, and work without AI too."
      >
        <ul aria-label="What you can try" className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
          {FEATURES.map(({ title, text, Icon, kind }) => (
            <li key={title} className="rounded-2xl border border-line bg-card p-5 shadow-sm">
              <div className="flex items-start justify-between gap-3">
                <span
                  aria-hidden="true"
                  className={`flex h-10 w-10 items-center justify-center rounded-xl ${
                    kind === 'rules' ? 'bg-brand-50 text-link' : 'bg-blue-50 text-accent'
                  }`}
                >
                  <Icon className="h-5 w-5" />
                </span>
                <span
                  className={`rounded-full px-2.5 py-0.5 text-xs font-medium ring-1 ring-inset ${
                    kind === 'rules'
                      ? 'bg-green-50 text-green-800 ring-green-600/20'
                      : 'bg-blue-50 text-blue-800 ring-blue-600/20'
                  }`}
                >
                  {KIND_LABEL[kind]}
                </span>
              </div>
              <h3 className="mt-3 font-semibold text-ink">{title}</h3>
              <p className="mt-1 text-sm text-ink-muted">{text}</p>
            </li>
          ))}
        </ul>
      </Section>

      <Section
        id="technology"
        title="How it is built"
        intro="A full-stack portfolio project: one deployable application with clear module boundaries."
      >
        <dl className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3 2xl:grid-cols-5">
          {STACK.map(({ title, items, Icon }) => (
            <div key={title} className="rounded-2xl border border-line bg-card p-5 shadow-sm">
              <dt className="flex items-center gap-2 font-semibold text-ink">
                <Icon aria-hidden="true" className="h-4 w-4 text-brand-600" />
                {title}
              </dt>
              <dd className="mt-2 text-sm text-ink-muted">{items}</dd>
            </div>
          ))}
        </dl>
      </Section>

      <nav
        aria-label="On this page"
        className="flex flex-wrap items-center justify-center gap-x-6 gap-y-2 border-t border-line pt-6 text-sm"
      >
        <a href="#workflow" className="text-ink-muted hover:text-link">
          How it works
        </a>
        <a href="#features" className="text-ink-muted hover:text-link">
          What you can try
        </a>
        <a href="#technology" className="text-ink-muted hover:text-link">
          How it is built
        </a>
        <Link to="/system-status" className="text-ink-muted hover:text-link">
          System status
        </Link>
      </nav>
    </div>
  );
}

function Section({
  id,
  title,
  intro,
  children,
}: {
  id: string;
  title: string;
  intro: string;
  children: React.ReactNode;
}) {
  return (
    <section id={id} aria-labelledby={`${id}-heading`} className="scroll-mt-6 space-y-6">
      <div className="max-w-2xl">
        <h2 id={`${id}-heading`} className="text-2xl font-semibold tracking-tight text-ink">
          {title}
        </h2>
        <p className="mt-1 text-ink-muted">{intro}</p>
      </div>
      {children}
    </section>
  );
}

/** Decorative only: an invoice card that has passed matching. */
function HeroIllustration() {
  return (
    <div aria-hidden="true" className="relative mx-auto hidden w-full max-w-xs lg:block">
      {/*
        A white card in both themes. The dark theme reverses the slate and green scales, so the card uses fixed
        values (Tailwind's slate-900/600/200/100 and green-700) instead of those classes.
      */}
      <div className="rotate-3 rounded-2xl bg-white p-5 text-[#0f172a] shadow-2xl">
        <div className="flex items-center gap-2 text-brand-700">
          <FileText className="h-5 w-5" />
          <span className="text-sm font-bold tracking-wide uppercase">Invoice</span>
        </div>
        <div className="mt-4 space-y-2">
          <div className="h-2.5 w-3/4 rounded bg-[#e2e8f0]" />
          <div className="h-2.5 w-1/2 rounded bg-[#e2e8f0]" />
          <div className="h-2.5 w-2/3 rounded bg-[#e2e8f0]" />
        </div>
        <div className="mt-5 flex items-center justify-between gap-3 rounded-xl bg-[#f1f5f9] px-3 py-2 text-sm">
          <span className="text-[#475569]">PO · receipt · invoice</span>
          <span className="font-semibold text-[#15803d]">Matched</span>
        </div>
      </div>
      {/* Top corner, clear of the "Matched" row. */}
      <span className="absolute -top-5 -right-3 flex h-14 w-14 items-center justify-center rounded-full bg-success text-white shadow-xl ring-4 ring-white/30">
        <CircleCheck className="h-8 w-8" />
      </span>
    </div>
  );
}
