import { createContext, useContext } from 'react';

import type { DemoSession } from '../../types/session';

export type SessionState =
  | { status: 'loading' }
  | { status: 'anonymous'; notice?: string }
  | { status: 'active'; session: DemoSession };

export interface SessionContextValue {
  state: SessionState;
  /** Starts a new demo (replaces any current one). */
  start: () => Promise<void>;
  /** Acts as another identity of the same workspace. */
  switchTo: (actorId: string) => Promise<void>;
  /** Ends the demo and discards its workspace. */
  end: () => Promise<void>;
  /** Replaces the workspace with fresh demo data, keeping the current identity. */
  reset: () => Promise<void>;
}

export const SessionContext = createContext<SessionContextValue | undefined>(undefined);

export function useSession(): SessionContextValue {
  const value = useContext(SessionContext);
  if (!value) throw new Error('useSession must be used inside <SessionProvider>');
  return value;
}
