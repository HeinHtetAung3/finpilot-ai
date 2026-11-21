import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';

import { invoiceKeys } from '../invoices/invoiceQueries';
import {
  getMatchingResult,
  listInvoiceExceptions,
  listMatchingRuns,
  runMatching,
} from './matchingApi';

export const matchingKeys = {
  runs: (invoiceId: string) => ['matching', 'runs', invoiceId] as const,
  result: (runId: string) => ['matching', 'result', runId] as const,
  invoiceExceptions: (invoiceId: string) => ['exceptions', 'invoice', invoiceId] as const,
};

export function useMatchingRuns(invoiceId: string) {
  return useQuery({
    queryKey: matchingKeys.runs(invoiceId),
    queryFn: ({ signal }) => listMatchingRuns(invoiceId, signal),
  });
}

export function useMatchingResult(runId: string | undefined) {
  return useQuery({
    queryKey: matchingKeys.result(runId ?? ''),
    queryFn: ({ signal }) => getMatchingResult(runId ?? '', signal),
    enabled: runId !== undefined,
  });
}

export function useInvoiceExceptions(invoiceId: string) {
  return useQuery({
    queryKey: matchingKeys.invoiceExceptions(invoiceId),
    queryFn: ({ signal }) => listInvoiceExceptions(invoiceId, signal),
  });
}

/**
 * Run matching: the new run is stored in the cache; the invoice (match status), its history, its run list and every
 * exception query are refreshed, since a run opens and resolves exceptions.
 */
export function useRunMatching(invoiceId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => runMatching(invoiceId),
    onSuccess: (result) => {
      queryClient.setQueryData(matchingKeys.result(result.id), result);
      return Promise.all([
        queryClient.invalidateQueries({ queryKey: invoiceKeys.detail(invoiceId) }),
        queryClient.invalidateQueries({ queryKey: invoiceKeys.history(invoiceId) }),
        queryClient.invalidateQueries({ queryKey: ['invoices', 'list'] }),
        queryClient.invalidateQueries({ queryKey: matchingKeys.runs(invoiceId) }),
        queryClient.invalidateQueries({ queryKey: ['exceptions'] }),
      ]);
    },
  });
}
