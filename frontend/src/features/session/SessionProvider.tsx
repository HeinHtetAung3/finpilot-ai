import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react';

import { ApiError, setCsrfToken } from '../../lib/apiClient';
import type { DemoSession } from '../../types/session';
import { SessionContext, type SessionState } from './SessionContext';
import { endDemo, fetchSession, resetWorkspace, startDemo, switchActor } from './sessionApi';

/**
 * Holds the current demo session for the whole app. On load it asks the server whether the HttpOnly session
 * cookie is still valid (`GET /demo/session`); the CSRF token from the response is kept in memory only.
 */
export function SessionProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<SessionState>({ status: 'loading' });

  const activate = useCallback((session: DemoSession) => {
    setCsrfToken(session.csrfToken);
    setState({ status: 'active', session });
  }, []);

  const clear = useCallback((notice?: string) => {
    setCsrfToken(undefined);
    setState({ status: 'anonymous', notice });
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    fetchSession(controller.signal)
      .then(activate)
      .catch(() => {
        if (controller.signal.aborted) return;
        // 401 simply means "no demo yet"; any other failure also leaves the visitor on the landing page,
        // where starting a demo surfaces a clear error if the backend is unreachable.
        clear();
      });
    return () => controller.abort();
  }, [activate, clear]);

  const handleSessionError = useCallback(
    (error: unknown): never => {
      if (error instanceof ApiError && error.status === 401) {
        clear('Your demo session has ended. Start a new one to continue.');
      }
      throw error;
    },
    [clear],
  );

  const value = useMemo(
    () => ({
      state,
      start: () => startDemo().then(activate),
      switchTo: (actorId: string) => switchActor(actorId).then(activate, handleSessionError),
      end: () =>
        endDemo().then(
          () => clear('Demo ended. Its data will be deleted shortly.'),
          handleSessionError,
        ),
      reset: () => resetWorkspace().then(activate, handleSessionError),
    }),
    [state, activate, clear, handleSessionError],
  );

  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>;
}
