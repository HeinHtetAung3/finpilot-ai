import { useId, useState } from 'react';

import { useSession } from '../features/session/SessionContext';
import type { DemoActor } from '../types/session';
import { useConfirm } from './ui';

/** Identity colours (ui-design §3): clerk teal, approver violet, both roles amber. Never the only signal. */
function tone(actor: DemoActor): { dot: string; label: string } {
  const clerk = actor.roles.includes('AP_CLERK');
  const approver = actor.roles.includes('APPROVER');
  if (clerk && approver) return { dot: 'bg-amber-500', label: 'clerk and approver' };
  if (approver) return { dot: 'bg-violet-600', label: 'approver' };
  return { dot: 'bg-teal-500', label: 'clerk' };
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

/**
 * Shows who the visitor is acting as and lets them switch identity after a confirmation. The switch happens on the
 * server (session token and CSRF token are rotated); this control only chooses among the workspace's identities.
 */
export function ActorSwitcher() {
  const { state, switchTo } = useSession();
  const selectId = useId();
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string>();
  const confirm = useConfirm();

  if (state.status !== 'active') return null;
  const { actor, availableActors } = state.session;
  const current = tone(actor);

  const onChange = async (actorId: string) => {
    const target = availableActors.find((a) => a.id === actorId);
    if (!target || actorId === actor.id) return;
    // The select stays on the current identity until the server confirms the switch, so a cancel changes nothing.
    const ok = await confirm({
      title: `Switch to ${target.displayName} (${target.title})?`,
      message: consequence(target),
      confirmLabel: `Switch to ${target.displayName}`,
    });
    if (!ok) return;
    setPending(true);
    setError(undefined);
    try {
      await switchTo(actorId);
    } catch {
      setError('Could not switch identity.');
    } finally {
      setPending(false);
    }
  };

  return (
    <div className="flex min-w-0 max-w-full items-center gap-2">
      <label htmlFor={selectId} className="shrink-0 text-sm text-slate-600">
        Acting as
      </label>
      <span
        aria-hidden="true"
        title={current.label}
        data-testid="identity-colour"
        className={`h-2.5 w-2.5 shrink-0 rounded-full ${current.dot}`}
      />
      <select
        id={selectId}
        value={actor.id}
        disabled={pending}
        onChange={(event) => void onChange(event.target.value)}
        className="min-w-0 max-w-full truncate rounded-lg border border-slate-300 bg-card px-2 py-1 text-sm font-medium text-slate-900 focus-visible:outline-2 focus-visible:outline-brand-700"
      >
        {availableActors.map((option) => (
          <option key={option.id} value={option.id}>
            {option.displayName} — {option.title}
          </option>
        ))}
      </select>
      {error && (
        <span role="alert" className="text-xs text-rose-700">
          {error}
        </span>
      )}
    </div>
  );
}
