import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';

import type { Extraction } from '../../types/extraction';
import type { InvoiceRequest } from '../../types/invoice';
import { invoiceKeys } from '../invoices/invoiceQueries';
import {
  confirmExtraction,
  discardExtraction,
  getExtraction,
  getExtractionOptions,
  listExtractions,
  startExtraction,
  startSampleExtraction,
} from './extractionApi';

export const extractionKeys = {
  all: ['extractions'] as const,
  options: ['extractions', 'options'] as const,
  list: (page: number) => ['extractions', 'list', page] as const,
  detail: (id: string) => ['extractions', 'detail', id] as const,
};

export function useExtractionOptions() {
  return useQuery({
    queryKey: extractionKeys.options,
    queryFn: ({ signal }) => getExtractionOptions(signal),
  });
}

export function useExtractions(page: number) {
  return useQuery({
    queryKey: extractionKeys.list(page),
    queryFn: ({ signal }) => listExtractions(page, signal),
    placeholderData: keepPreviousData,
  });
}

/** Polls only while the document is still being read (e.g. opened in a second tab). */
export function useExtraction(id: string) {
  return useQuery({
    queryKey: extractionKeys.detail(id),
    queryFn: ({ signal }) => getExtraction(id, signal),
    refetchInterval: (query) => (query.state.data?.status === 'PENDING' ? 2000 : false),
  });
}

export type ReadingInput = { file: File } | { sampleId: string };

/** Upload a file or read a bundled sample. Refreshes on failure too: a refused attempt may have used the quota. */
export function useStartExtraction() {
  const queryClient = useQueryClient();
  return useMutation<Extraction, unknown, ReadingInput>({
    mutationFn: (input) =>
      'file' in input ? startExtraction(input.file) : startSampleExtraction(input.sampleId),
    onSuccess: (extraction) =>
      queryClient.setQueryData(extractionKeys.detail(extraction.id), extraction),
    onSettled: () =>
      queryClient.invalidateQueries({
        queryKey: extractionKeys.all,
        predicate: (query) => query.queryKey[1] !== 'detail',
      }),
  });
}

/** Confirm creates a draft, so every invoice view is stale. The detail is left alone: the page moves on. */
export function useConfirmExtraction(id: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (request: InvoiceRequest) => confirmExtraction(id, request),
    onSuccess: (extraction) => {
      queryClient.setQueryData(extractionKeys.detail(id), extraction);
      return Promise.all([
        queryClient.invalidateQueries({ queryKey: invoiceKeys.all }),
        queryClient.invalidateQueries({
          queryKey: extractionKeys.all,
          predicate: (query) => query.queryKey[1] !== 'detail',
        }),
      ]);
    },
  });
}

export function useDiscardExtraction(id: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => discardExtraction(id),
    onSettled: () => queryClient.invalidateQueries({ queryKey: extractionKeys.all }),
  });
}
