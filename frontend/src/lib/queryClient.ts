import { QueryClient } from '@tanstack/react-query';

import { ApiError } from './apiClient';

/**
 * Server-state cache for the whole app (TanStack Query).
 * - Client errors (4xx) are never retried: repeating a 403/404/409 cannot succeed.
 * - Network and 5xx errors are retried once, after 300 ms.
 * - Data is considered fresh for 30 s; mutations invalidate what they change.
 */
export function createQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 30_000,
        refetchOnWindowFocus: false,
        retry: (failureCount, error) =>
          !(error instanceof ApiError && error.status < 500) && failureCount < 1,
        retryDelay: 300,
      },
      mutations: { retry: false },
    },
  });
}
