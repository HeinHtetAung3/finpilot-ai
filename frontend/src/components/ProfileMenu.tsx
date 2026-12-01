import { Activity, ChevronDown, LogOut, Monitor, Moon, Settings, Sun } from 'lucide-react';
import { useEffect, useId, useRef, useState, type ReactNode } from 'react';
import { Link, useLocation } from 'react-router';

import { useEndDemo } from '../features/session/endDemo';
import { useSession } from '../features/session/SessionContext';
import { useTheme, type ThemeChoice } from '../lib/theme';
import { formatTimeRemaining } from '../lib/timeRemaining';
import { useNow } from '../lib/useNow';
import type { DemoActor } from '../types/session';
import { useConfirm, useToast } from './ui';

/** Identity colours (ui-design §3): clerk teal, approver violet, both roles amber. Never the only signal. */
function tone(actor: DemoActor): { avatar: string; label: string } {
  const clerk = actor.roles.includes('AP_CLERK');
  const approver = actor.roles.includes('APPROVER');
  if (clerk && approver)
    return { avatar: 'bg-amber-500 text-amber-950', label: 'clerk and approver' };
  if (approver) return { avatar: 'bg-violet-600 text-white', label: 'approver' };
  return { avatar: 'bg-teal-600 text-white', label: 'clerk' };
}

/** What changes for the visitor, said before the switch (ui-design §3). */
function consequence(actor: DemoActor): string {
  const clerk = actor.roles.includes('AP_CLERK');
  const approver = actor.roles.includes('APPROVER');
  if (clerk && approver) {
    return 'You will have clerk and approval actions, but you still cannot approve your own submissions.';
  }
  if (approver) return "You'll see approval actions instead of clerk actions.";
  return "You'll see clerk actions instead of approval actions.";
}

function initials(name: string): string {
  return name
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((part) => part[0].toUpperCase())
    .join('');
}

function Avatar({
  actor,
  size = 'h-8 w-8 text-xs',
  testId,
}: {
  actor: DemoActor;
  size?: string;
  testId?: string;
}) {
  const { avatar, label } = tone(actor);
  return (
    <span
      aria-hidden="true"
      title={label}
      data-testid={testId}
      className={`flex shrink-0 items-center justify-center rounded-full font-bold ${size} ${avatar}`}
    >
      {initials(actor.displayName)}
    </span>
  );
}

const APPEARANCE: { value: ThemeChoice; label: string; Icon: typeof Sun }[] = [
  { value: 'system', label: 'System', Icon: Monitor },
  { value: 'dark', label: 'Dark', Icon: Moon },
  { value: 'light', label: 'Light', Icon: Sun },
];

/**
 * The visitor's profile in the top bar: who they are acting as (always visible), and in its panel switching identity,
 * appearance, settings and ending the demo. The identity switch happens on the server (session and CSRF tokens are
 * rotated) after a confirmation; this control only chooses among the workspace's identities.
 */
export function ProfileMenu() {
  const { state, switchTo } = useSession();
  const { choice, setChoice } = useTheme();
  const confirm = useConfirm();
  const toast = useToast();
  const now = useNow();
  const { pathname } = useLocation();
  const panelId = useId();
  const buttonRef = useRef<HTMLButtonElement>(null);
  const panelRef = useRef<HTMLDivElement>(null);
  // The panel belongs to the page it was opened on, so any navigation closes it.
  const [openOn, setOpenOn] = useState<string | null>(null);
  const open = openOn === pathname;
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string>();
  const onEnd = useEndDemo(() => toast.error('The demo could not be ended. Please try again.'));

  useEffect(() => {
    if (!open) return;
    const onKey = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') return;
      setOpenOn(null);
      buttonRef.current?.focus();
    };
    const onPointer = (event: PointerEvent) => {
      const target = event.target as Node;
      if (!panelRef.current?.contains(target) && !buttonRef.current?.contains(target)) {
        setOpenOn(null);
      }
    };
    window.addEventListener('keydown', onKey);
    document.addEventListener('pointerdown', onPointer);
    return () => {
      window.removeEventListener('keydown', onKey);
      document.removeEventListener('pointerdown', onPointer);
    };
  }, [open]);

  if (state.status !== 'active') return null;
  const { actor, availableActors, workspace } = state.session;
  const close = () => setOpenOn(null);

  const onSwitch = async (target: DemoActor) => {
    if (target.id === actor.id) return;
    // The confirmation is a modal of its own; the choice stays on the current identity until the server confirms.
    close();
    const ok = await confirm({
      title: `Switch to ${target.displayName} (${target.title})?`,
      message: consequence(target),
      confirmLabel: `Switch to ${target.displayName}`,
    });
    if (!ok) return;
    setPending(true);
    setError(undefined);
    try {
      await switchTo(target.id);
    } catch {
      setError('Could not switch identity.');
    } finally {
      setPending(false);
    }
  };

  return (
    <div className="relative">
      <button
        ref={buttonRef}
        type="button"
        onClick={() => setOpenOn(open ? null : pathname)}
        aria-expanded={open}
        aria-controls={panelId}
        aria-label={`Acting as ${actor.displayName}, ${actor.title}. Profile and settings`}
        disabled={pending}
        className="flex items-center gap-2 rounded-full border border-line bg-card py-1 pr-2 pl-1 text-left hover:border-brand-300 focus-visible:outline-2 focus-visible:outline-brand-600 disabled:opacity-60 sm:rounded-xl"
      >
        <Avatar actor={actor} testId="identity-colour" />
        {/* Always obvious which identity the visitor is acting as (ui-design §1). */}
        <span aria-hidden="true" className="hidden leading-tight sm:block">
          <span className="block max-w-40 truncate text-sm font-medium text-ink">
            {actor.displayName}
          </span>
          <span className="block max-w-40 truncate text-xs text-ink-muted">{actor.title}</span>
        </span>
        <ChevronDown
          aria-hidden="true"
          className={`h-4 w-4 text-ink-muted transition-transform ${open ? 'rotate-180' : ''}`}
        />
      </button>
      {error && (
        <span
          role="alert"
          className="absolute top-full right-0 mt-1 text-xs whitespace-nowrap text-rose-700"
        >
          {error}
        </span>
      )}

      {open && (
        <div
          ref={panelRef}
          id={panelId}
          role="dialog"
          aria-label="Profile and settings"
          className="absolute top-full right-0 z-40 mt-2 w-80 max-w-[calc(100vw-2rem)] overflow-hidden rounded-xl border border-line bg-card text-sm text-ink shadow-xl"
        >
          <div className="flex items-center gap-3 border-b border-line px-4 py-3">
            <Avatar actor={actor} size="h-10 w-10 text-sm" />
            <div className="min-w-0">
              <p className="truncate font-semibold">{actor.displayName}</p>
              <p className="truncate text-xs text-ink-muted">
                {actor.title} · Demo workspace,{' '}
                {formatTimeRemaining(new Date(workspace.expiresAt), now)} left
              </p>
            </div>
          </div>

          <Section
            title="Act as"
            hint="Each identity sees its own actions. You still cannot approve your own work."
          >
            <div role="radiogroup" aria-label="Act as" className="space-y-1">
              {availableActors.map((option) => {
                const current = option.id === actor.id;
                return (
                  <label
                    key={option.id}
                    className={`flex cursor-pointer items-center gap-3 rounded-lg px-2 py-1.5 has-focus-visible:outline-2 has-focus-visible:outline-brand-600 ${
                      current ? 'bg-brand-50 ring-1 ring-brand-200 ring-inset' : 'hover:bg-page'
                    }`}
                  >
                    <input
                      type="radio"
                      name={`${panelId}-actor`}
                      aria-label={`${option.displayName}, ${option.title}`}
                      className="sr-only"
                      checked={current}
                      onChange={() => void onSwitch(option)}
                    />
                    <Avatar actor={option} size="h-7 w-7 text-[11px]" />
                    <span className="min-w-0 flex-1 leading-tight">
                      <span className="block truncate font-medium">{option.displayName}</span>
                      <span className="block truncate text-xs text-ink-muted">{option.title}</span>
                    </span>
                    {current && <span className="text-xs font-medium text-brand-700">Current</span>}
                  </label>
                );
              })}
            </div>
          </Section>

          <Section title="Appearance" hint="For this browser. Remembered on this device.">
            <div
              role="radiogroup"
              aria-label="Appearance"
              className="grid grid-cols-3 gap-1 rounded-lg bg-page p-1"
            >
              {APPEARANCE.map(({ value, label, Icon }) => {
                const selected = choice === value;
                return (
                  <label
                    key={value}
                    className={`flex cursor-pointer items-center justify-center gap-1.5 rounded-md px-2 py-1.5 text-xs font-medium has-focus-visible:outline-2 has-focus-visible:outline-brand-600 ${
                      selected
                        ? 'bg-card text-ink shadow-sm ring-1 ring-line'
                        : 'text-ink-muted hover:text-ink'
                    }`}
                  >
                    <input
                      type="radio"
                      name={`${panelId}-appearance`}
                      className="sr-only"
                      checked={selected}
                      onChange={() => setChoice(value)}
                    />
                    <Icon aria-hidden="true" className="h-3.5 w-3.5" />
                    {label}
                  </label>
                );
              })}
            </div>
          </Section>

          <div className="border-b border-line py-1">
            <MenuLink to="/app/workspace" Icon={Settings}>
              Workspace settings
            </MenuLink>
            <MenuLink to="/system-status" Icon={Activity}>
              System status
            </MenuLink>
          </div>
          <div className="py-1">
            <button
              type="button"
              onClick={() => {
                close();
                void onEnd();
              }}
              className="flex w-full items-start gap-3 px-4 py-2 text-left hover:bg-page focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-brand-600"
            >
              <LogOut aria-hidden="true" className="mt-0.5 h-4 w-4 text-rose-700" />
              <span className="leading-tight">
                <span className="block font-medium text-rose-700">End demo</span>
                <span className="block text-xs text-ink-muted">
                  Discards this workspace and its data
                </span>
              </span>
            </button>
          </div>
        </div>
      )}
    </div>
  );
}

function Section({ title, hint, children }: { title: string; hint: string; children: ReactNode }) {
  return (
    <div className="space-y-2 border-b border-line px-4 py-3">
      <div>
        <p className="text-xs font-semibold tracking-wide text-ink-muted uppercase">{title}</p>
        <p className="text-xs text-ink-muted">{hint}</p>
      </div>
      {children}
    </div>
  );
}

function MenuLink({ to, Icon, children }: { to: string; Icon: typeof Sun; children: ReactNode }) {
  return (
    <Link
      to={to}
      className="flex items-center gap-3 px-4 py-2 hover:bg-page focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-brand-600"
    >
      <Icon aria-hidden="true" className="h-4 w-4 text-ink-muted" />
      {children}
    </Link>
  );
}
