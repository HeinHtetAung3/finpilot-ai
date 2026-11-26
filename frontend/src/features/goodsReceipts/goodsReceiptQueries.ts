import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';

import type { GoodsReceiptListParams, PostGoodsReceiptRequest } from '../../types/goodsReceipt';
import { purchaseOrderKeys } from '../purchaseOrders/purchaseOrderQueries';
import {
  getGoodsReceipt,
  getOrderReceiving,
  listGoodsReceipts,
  postGoodsReceipt,
} from './goodsReceiptApi';

export const goodsReceiptKeys = {
  all: ['goods-receipts'] as const,
  list: (params: GoodsReceiptListParams) => ['goods-receipts', 'list', params] as const,
  detail: (id: string) => ['goods-receipts', 'detail', id] as const,
  forOrder: (purchaseOrderId: string) => ['goods-receipts', 'order', purchaseOrderId] as const,
};

export function useOrderReceiving(purchaseOrderId: string, enabled = true) {
  return useQuery({
    queryKey: goodsReceiptKeys.forOrder(purchaseOrderId),
    queryFn: ({ signal }) => getOrderReceiving(purchaseOrderId, signal),
    enabled,
  });
}

export function useGoodsReceipts(params: GoodsReceiptListParams) {
  return useQuery({
    queryKey: goodsReceiptKeys.list(params),
    queryFn: ({ signal }) => listGoodsReceipts(params, signal),
    placeholderData: keepPreviousData,
  });
}

export function useGoodsReceipt(id: string) {
  return useQuery({
    queryKey: goodsReceiptKeys.detail(id),
    queryFn: ({ signal }) => getGoodsReceipt(id, signal),
  });
}

/**
 * After posting: the receipt, its order's progress and status, and every list are stale. So are the invoices billing
 * that order: the server marks their matching result outdated (WF-24), and the invoice history records it.
 */
export function usePostGoodsReceipt(purchaseOrderId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ request, key }: { request: PostGoodsReceiptRequest; key: string }) =>
      postGoodsReceipt(purchaseOrderId, request, key),
    onSuccess: (receipt) => {
      queryClient.setQueryData(goodsReceiptKeys.detail(receipt.id), receipt);
      return Promise.all([
        queryClient.invalidateQueries({ queryKey: goodsReceiptKeys.all }),
        queryClient.invalidateQueries({ queryKey: purchaseOrderKeys.detail(purchaseOrderId) }),
        queryClient.invalidateQueries({ queryKey: ['purchase-orders', 'list'] }),
        queryClient.invalidateQueries({ queryKey: ['invoices'] }),
      ]);
    },
  });
}
