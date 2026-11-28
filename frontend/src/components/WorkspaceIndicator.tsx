import { Clock } from 'lucide-react';
import { Link } from 'react-router';

import { useSession } from '../features/session/SessionContext';
import { formatTimeRemaining } from '../lib/timeRemaining';
import { useNow } from '../lib/useNow';

/**
 * Which workspace the visitor is in (ui-design §12.6 D5). Each visitor owns exactly one temporary workspace, so this
 * is an indicator, not a selector; it links to the workspace settings.
 */
export function WorkspaceIndicator() {
  const { state } = useSession();
  const now = useNow();
  if (state.status !== 'active') return null;
  const { workspace } = state.session;
  const left = formatTimeRemaining(new Date(workspace.expiresAt), now);

  return (
    <Link
      to="/app/workspace"
      aria-label={`Your demo workspace, seed version ${workspace.seedVersion}, ${left} left. Open workspace settings`}
      className="flex items-center gap-3 rounded-xl border border-line bg-page px-3 py-1.5 text-sm hover:border-brand-300 focus-visible:outline-2 focus-visible:outline-brand-600"
    >
      <span
        aria-hidden="true"
        className="flex h-7 w-7 items-center justify-center rounded-lg bg-brand-600 text-xs font-bold text-white"
      >
        DW
      </span>
      <span aria-hidden="true" className="leading-tight">
        <span className="block font-medium text-ink">Demo workspace</span>
        <span className="flex items-center gap-1 text-xs text-ink-muted">
          <Clock className="h-3 w-3" />
          {left} left · seed v{workspace.seedVersion}
        </span>
      </span>
    </Link>
  );
}
