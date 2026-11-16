import { useId, useState } from 'react';

import { useSession } from '../features/session/SessionContext';

/**
 * Shows who the visitor is acting as and lets them switch identity. The switch happens on the server
 * (session token and CSRF token are rotated); this control only chooses among the workspace's identities.
 */
export function ActorSwitcher() {
  const { state, switchTo } = useSession();
  const selectId = useId();
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string>();

  if (state.status !== 'active') return null;
  const { actor, availableActors } = state.session;

  const onChange = async (actorId: string) => {
    if (actorId === actor.id) return;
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
    <div className="flex items-center gap-2">
      <label htmlFor={selectId} className="text-sm text-slate-600">
        Acting as
      </label>
      <select
        id={selectId}
        value={actor.id}
        disabled={pending}
        onChange={(event) => void onChange(event.target.value)}
        className="rounded-lg border border-slate-300 bg-white px-2 py-1 text-sm font-medium text-slate-900 focus-visible:outline-2 focus-visible:outline-teal-700"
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
