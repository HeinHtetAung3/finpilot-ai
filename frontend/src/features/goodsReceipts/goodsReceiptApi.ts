import { apiGet, apiPost } from '../../lib/apiClient';
import type { PageResponse } from '../../types/api';
import type {
  GoodsReceipt,
  GoodsReceiptListParams,
  GoodsReceiptSummary,
  OrderReceiving,
  PostGoodsReceiptRequest,
} from '../../types/goodsReceipt';

const order = (id: string) => `/api/v1/purchase-orders/${encodeURIComponent(id)}/receipts`;

export const getOrderReceiving = (purchaseOrderId: string, signal?: AbortSignal) =>
  apiGet<OrderReceiving>(order(purchaseOrderId), { signal });

/**
 * Posts a receipt. The `idempotencyKey` belongs to one form submission: a retried request (network error,
 * double click) with the same key and body returns the receipt that was already posted instead of a second one.
 */
export const postGoodsReceipt = (
  purchaseOrderId: string,
  request: PostGoodsReceiptRequest,
  idempotencyKey: string,
) =>
  apiPost<GoodsReceipt>(order(purchaseOrderId), request, {
    headers: { 'Idempotency-Key': idempotencyKey },
  });

export function listGoodsReceipts(params: GoodsReceiptListParams, signal?: AbortSignal) {
  const query = new URLSearchParams();
  if (params.from) query.set('from', params.from);
  if (params.to) query.set('to', params.to);
  if (params.page) query.set('page', String(params.page));
  const suffix = query.size > 0 ? `?${query}` : '';
  return apiGet<PageResponse<GoodsReceiptSummary>>(`/api/v1/goods-receipts${suffix}`, { signal });
}

export const getGoodsReceipt = (id: string, signal?: AbortSignal) =>
  apiGet<GoodsReceipt>(`/api/v1/goods-receipts/${encodeURIComponent(id)}`, { signal });
