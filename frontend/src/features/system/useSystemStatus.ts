import { useCallback, useEffect, useState } from 'react';

import { ApiError } from '../../lib/apiClient';
import type { HealthResponse, PingResponse } from '../../types/system';
import { fetchHealth, fetchPing } from './systemApi';

export type CheckState<T> =
  { state: 'loading' } | { state: 'ok'; data: T } | { state: 'error'; message: string };

export interface SystemStatus {
  ping: CheckState<PingResponse>;
  health: CheckState<HealthResponse>;
  checkedAt?: Date;
  refresh: () => void;
}

function describeError(error: unknown): string {
  if (error instanceof ApiError) return `HTTP ${error.status}`;
  if (error instanceof Error) return error.message;
  return 'Unknown error';
}

/**
 * Runs the ping and health checks in parallel; optionally re-checks every `pollMs` milliseconds.
 * In-flight requests are aborted on unmount or when a newer check starts.
 */
export function useSystemStatus(pollMs?: number): SystemStatus {
  const [ping, setPing] = useState<CheckState<PingResponse>>({ state: 'loading' });
  const [health, setHealth] = useState<CheckState<HealthResponse>>({ state: 'loading' });
  const [checkedAt, setCheckedAt] = useState<Date>();
  const [runId, setRunId] = useState(0);

  const refresh = useCallback(() => setRunId((id) => id + 1), []);

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;

    const run = async () => {
      const [pingResult, healthResult] = await Promise.allSettled([
        fetchPing({ signal }),
        fetchHealth({ signal }),
      ]);
      if (signal.aborted) return;
      setPing(
        pingResult.status === 'fulfilled'
          ? { state: 'ok', data: pingResult.value }
          : { state: 'error', message: describeError(pingResult.reason) },
      );
      setHealth(
        healthResult.status === 'fulfilled'
          ? { state: 'ok', data: healthResult.value }
          : { state: 'error', message: describeError(healthResult.reason) },
      );
      setCheckedAt(new Date());
    };

    void run();
    const interval = pollMs ? window.setInterval(() => void run(), pollMs) : undefined;
    return () => {
      controller.abort();
      if (interval) window.clearInterval(interval);
    };
  }, [pollMs, runId]);

  return { ping, health, checkedAt, refresh };
}
