import { useQueryClient } from '@tanstack/react-query';
import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react';

import { ApiError, setCsrfToken } from '../../lib/apiClient';
import type { DemoSession } from '../../types/session';
import { SessionContext, type SessionState } from './SessionContext';
import { endDemo, fetchSession, resetWorkspace, startDemo, switchActor } from './sessionApi';

/**
 * Holds the current demo session for the whole app. On load it asks the server whether the HttpOnly session
 * cookie is still valid (`GET /demo/session`); the CSRF token from the response is kept in memory only.
 *
 * Whenever the identity or workspace changes (start, switch, reset, end) the whole server-state cache is cleared,
 * so no screen can show data fetched as a different identity or from a discarded workspace.
 */
export function SessionProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<SessionState>({ status: 'loading' });
  const queryClient = useQueryClient();

  const activate = useCallback(
    (session: DemoSession) => {
      queryClient.clear();
      setCsrfToken(session.csrfToken);
      setState({ status: 'active', session });
    },
    [queryClient],
  );

  const clear = useCallback(
    (notice?: string) => {
      queryClient.clear();
      setCsrfToken(undefined);
      setState({ status: 'anonymous', notice });
    },
    [queryClient],
  );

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

  // A demo can end while it is used (expiry, cleanup, ended in another tab). Any request answered with 401 then
  // returns the visitor to the start page with a notice, instead of error boxes inside a workspace that is gone.
  const active = state.status === 'active';
  useEffect(() => {
    if (!active) return;
    const ended = (error: unknown) => error instanceof ApiError && error.status === 401;
    const notice = 'Your demo session has ended. Start a new one to continue.';
    const unsubscribeQueries = queryClient.getQueryCache().subscribe((event) => {
      if (event.type === 'updated' && event.action.type === 'error' && ended(event.action.error)) {
        clear(notice);
      }
    });
    const unsubscribeMutations = queryClient.getMutationCache().subscribe((event) => {
      if (event.type === 'updated' && event.action.type === 'error' && ended(event.action.error)) {
        clear(notice);
      }
    });
    return () => {
      unsubscribeQueries();
      unsubscribeMutations();
    };
  }, [active, queryClient, clear]);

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
