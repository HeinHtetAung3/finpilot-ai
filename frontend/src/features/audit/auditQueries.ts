import { keepPreviousData, useQuery } from '@tanstack/react-query';

import type { AuditListParams } from '../../types/audit';
import { listAuditEvents } from './auditApi';

/** Every change anywhere adds an event, so the list is never considered fresh: it reloads whenever it is opened. */
export function useAuditEvents(params: AuditListParams) {
  return useQuery({
    queryKey: ['audit', 'list', params] as const,
    queryFn: ({ signal }) => listAuditEvents(params, signal),
    placeholderData: keepPreviousData,
    staleTime: 0,
  });
}
