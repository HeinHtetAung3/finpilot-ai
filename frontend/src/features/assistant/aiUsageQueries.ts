import { useQuery } from '@tanstack/react-query';

import { apiGet } from '../../lib/apiClient';
import type { AiUsage } from '../../types/aiUsage';

export const AI_USAGE_KEY = ['ai', 'usage'] as const;

/** What the AI features of this workspace can still do; read again after anything that may use quota. */
export function useAiUsage() {
  return useQuery({
    queryKey: AI_USAGE_KEY,
    queryFn: ({ signal }) => apiGet<AiUsage>('/api/v1/ai/usage', { signal }),
    staleTime: 0,
    refetchOnMount: 'always',
  });
}
