import { apiDelete, apiGet, apiPost, apiPostForm, apiPut } from '../../lib/apiClient';
import type { PageResponse } from '../../types/api';
import type {
  Invoice,
  InvoiceDocument,
  InvoiceHistoryEntry,
  InvoiceListParams,
  InvoiceRequest,
  InvoiceSummary,
} from '../../types/invoice';

const BASE = '/api/v1/invoices';
const one = (id: string) => `${BASE}/${encodeURIComponent(id)}`;

export function listInvoices(params: InvoiceListParams, signal?: AbortSignal) {
  const query = new URLSearchParams();
  if (params.q) query.set('q', params.q);
  if (params.status) query.set('status', params.status);
  if (params.matchStatus) query.set('matchStatus', params.matchStatus);
  if (params.supplierId) query.set('supplierId', params.supplierId);
  if (params.page) query.set('page', String(params.page));
  const suffix = query.size > 0 ? `?${query}` : '';
  return apiGet<PageResponse<InvoiceSummary>>(`${BASE}${suffix}`, { signal });
}

export const getInvoice = (id: string, signal?: AbortSignal) =>
  apiGet<Invoice>(one(id), { signal });

export const getInvoiceHistory = (id: string, signal?: AbortSignal) =>
  apiGet<InvoiceHistoryEntry[]>(`${one(id)}/history`, { signal });

export const createInvoice = (request: InvoiceRequest) => apiPost<Invoice>(BASE, request);

export const updateInvoice = (id: string, request: InvoiceRequest) =>
  apiPut<Invoice>(one(id), request);

export const discardInvoice = (id: string) => apiDelete(one(id));

const documents = (invoiceId: string) => `${one(invoiceId)}/documents`;

/** Same-origin URLs: the HttpOnly session cookie authenticates them; there are no public document links. */
export const documentContentUrl = (invoiceId: string, documentId: string) =>
  `${documents(invoiceId)}/${encodeURIComponent(documentId)}/content`;

export const documentPreviewUrl = (invoiceId: string, documentId: string) =>
  `${documents(invoiceId)}/${encodeURIComponent(documentId)}/preview`;

export function uploadInvoiceDocument(invoiceId: string, file: File) {
  const form = new FormData();
  form.append('file', file);
  // Up to 5 MB: allow longer than the default 5 s request timeout.
  return apiPostForm<InvoiceDocument>(documents(invoiceId), form, { timeoutMs: 60_000 });
}

export const removeInvoiceDocument = (invoiceId: string, documentId: string) =>
  apiDelete(`${documents(invoiceId)}/${encodeURIComponent(documentId)}`);
