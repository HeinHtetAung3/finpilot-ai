import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect } from 'react';

import { apiGet } from '../../lib/apiClient';
import type { WorkQueue, WorkTaskList } from '../../types/workQueue';

/**
 * What waits for the identity the visitor is acting as (api-design §3.14). Keyed by identity, since switching changes
 * the answer. Pages that show it read it fresh on every visit; the menu count reuses whatever is cached.
 */
export function useWorkQueue(actorId: string, { fresh = true }: { fresh?: boolean } = {}) {
  return useQuery({
    queryKey: ['work-queue', actorId],
    queryFn: ({ signal }) => apiGet<WorkQueue>('/api/v1/work-queue', { signal }),
    enabled: actorId !== '',
    ...(fresh ? { staleTime: 0, refetchOnMount: 'always' as const } : { staleTime: 30_000 }),
  });
}

/**
 * Almost any change in the workspace (issuing an order, matching, submitting, deciding, …) can change what waits, so
 * every successful change marks the queue and the task list as outdated; those on screen are read again.
 */
export function useWorkQueueFollowsChanges() {
  const queryClient = useQueryClient();
  useEffect(
    () =>
      queryClient.getMutationCache().subscribe((event) => {
        if (event.type === 'updated' && event.action.type === 'success') {
          void queryClient.invalidateQueries({ queryKey: ['work-queue'] });
        }
      }),
    [queryClient],
  );
}

/** The records behind the queue, one row each; read fresh on every visit and on Refresh. */
export function useWorkTasks(actorId: string) {
  return useQuery({
    queryKey: ['work-queue', actorId, 'tasks'],
    queryFn: ({ signal }) => apiGet<WorkTaskList>('/api/v1/work-queue/tasks', { signal }),
    enabled: actorId !== '',
    staleTime: 0,
    refetchOnMount: 'always',
  });
}
