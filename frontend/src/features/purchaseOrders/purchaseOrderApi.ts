import { apiDelete, apiGet, apiPost, apiPut } from '../../lib/apiClient';
import type { PageResponse } from '../../types/api';
import type {
  PurchaseOrder,
  PurchaseOrderListParams,
  PurchaseOrderRequest,
  PurchaseOrderSummary,
} from '../../types/purchaseOrder';

const BASE = '/api/v1/purchase-orders';
const one = (id: string) => `${BASE}/${encodeURIComponent(id)}`;

export function listPurchaseOrders(params: PurchaseOrderListParams, signal?: AbortSignal) {
  const query = new URLSearchParams();
  if (params.q) query.set('q', params.q);
  if (params.status) query.set('status', params.status);
  if (params.supplierId) query.set('supplierId', params.supplierId);
  if (params.page) query.set('page', String(params.page));
  const suffix = query.size > 0 ? `?${query}` : '';
  return apiGet<PageResponse<PurchaseOrderSummary>>(`${BASE}${suffix}`, { signal });
}

export const getPurchaseOrder = (id: string, signal?: AbortSignal) =>
  apiGet<PurchaseOrder>(one(id), { signal });

export const createPurchaseOrder = (request: PurchaseOrderRequest) =>
  apiPost<PurchaseOrder>(BASE, request);

export const updatePurchaseOrder = (id: string, request: PurchaseOrderRequest) =>
  apiPut<PurchaseOrder>(one(id), request);

export const issuePurchaseOrder = (id: string) => apiPost<PurchaseOrder>(`${one(id)}/issue`);

export const cancelPurchaseOrder = (id: string, reason: string) =>
  apiPost<PurchaseOrder>(`${one(id)}/cancel`, { reason });

/** Short close of a partly received order (decision D-D2). */
export const closePurchaseOrder = (id: string, reason: string) =>
  apiPost<PurchaseOrder>(`${one(id)}/close`, { reason });

export const discardPurchaseOrder = (id: string) => apiDelete(one(id));
