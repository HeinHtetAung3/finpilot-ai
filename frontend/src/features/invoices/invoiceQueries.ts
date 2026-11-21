import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';

import type { Invoice, InvoiceListParams, InvoiceRequest } from '../../types/invoice';
import {
  createInvoice,
  discardInvoice,
  getInvoice,
  getInvoiceHistory,
  listInvoices,
  removeInvoiceDocument,
  updateInvoice,
  uploadInvoiceDocument,
} from './invoiceApi';

export const invoiceKeys = {
  all: ['invoices'] as const,
  list: (params: InvoiceListParams) => ['invoices', 'list', params] as const,
  detail: (id: string) => ['invoices', 'detail', id] as const,
  history: (id: string) => ['invoices', 'history', id] as const,
};

export function useInvoices(params: InvoiceListParams) {
  return useQuery({
    queryKey: invoiceKeys.list(params),
    queryFn: ({ signal }) => listInvoices(params, signal),
    placeholderData: keepPreviousData,
  });
}

export function useInvoice(id: string) {
  return useQuery({
    queryKey: invoiceKeys.detail(id),
    queryFn: ({ signal }) => getInvoice(id, signal),
  });
}

export function useInvoiceHistory(id: string) {
  return useQuery({
    queryKey: invoiceKeys.history(id),
    queryFn: ({ signal }) => getInvoiceHistory(id, signal),
  });
}

/**
 * After any change: store the server's copy and refresh lists, histories and other details (another draft's
 * possible-duplicate list may have changed too).
 */
function useOnSaved() {
  const queryClient = useQueryClient();
  return (invoice: Invoice) => {
    queryClient.setQueryData(invoiceKeys.detail(invoice.id), invoice);
    return queryClient.invalidateQueries({
      queryKey: invoiceKeys.all,
      predicate: (query) => query.queryKey[2] !== invoice.id || query.queryKey[1] !== 'detail',
    });
  };
}

export function useCreateInvoice() {
  const onSaved = useOnSaved();
  return useMutation({
    mutationFn: (request: InvoiceRequest) => createInvoice(request),
    onSuccess: onSaved,
  });
}

export function useUpdateInvoice(id: string) {
  const onSaved = useOnSaved();
  return useMutation({
    mutationFn: (request: InvoiceRequest) => updateInvoice(id, request),
    onSuccess: onSaved,
  });
}

export function useDiscardInvoice(id: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => discardInvoice(id),
    onSuccess: () => {
      queryClient.removeQueries({ queryKey: invoiceKeys.detail(id) });
      return queryClient.invalidateQueries({ queryKey: invoiceKeys.all });
    },
  });
}

/** After a document change the invoice's document list and its history are stale. */
function useOnDocumentsChanged(invoiceId: string) {
  const queryClient = useQueryClient();
  return () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: invoiceKeys.detail(invoiceId) }),
      queryClient.invalidateQueries({ queryKey: invoiceKeys.history(invoiceId) }),
    ]);
}

export function useUploadInvoiceDocument(invoiceId: string) {
  const onChanged = useOnDocumentsChanged(invoiceId);
  return useMutation({
    mutationFn: (file: File) => uploadInvoiceDocument(invoiceId, file),
    onSuccess: onChanged,
  });
}

export function useRemoveInvoiceDocument(invoiceId: string) {
  const onChanged = useOnDocumentsChanged(invoiceId);
  return useMutation({
    mutationFn: (documentId: string) => removeInvoiceDocument(invoiceId, documentId),
    onSuccess: onChanged,
  });
}
