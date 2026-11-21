import { apiDelete, apiGet, apiPost, apiPut } from '../../lib/apiClient';
import type { PageResponse } from '../../types/api';
import type {
  Invoice,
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
