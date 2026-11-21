import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';

import type {
  PurchaseOrder,
  PurchaseOrderListParams,
  PurchaseOrderRequest,
} from '../../types/purchaseOrder';
import {
  cancelPurchaseOrder,
  closePurchaseOrder,
  createPurchaseOrder,
  discardPurchaseOrder,
  getPurchaseOrder,
  issuePurchaseOrder,
  listPurchaseOrders,
  updatePurchaseOrder,
} from './purchaseOrderApi';

export const purchaseOrderKeys = {
  all: ['purchase-orders'] as const,
  list: (params: PurchaseOrderListParams) => ['purchase-orders', 'list', params] as const,
  detail: (id: string) => ['purchase-orders', 'detail', id] as const,
};

export function usePurchaseOrders(params: PurchaseOrderListParams) {
  return useQuery({
    queryKey: purchaseOrderKeys.list(params),
    queryFn: ({ signal }) => listPurchaseOrders(params, signal),
    placeholderData: keepPreviousData,
  });
}

export function usePurchaseOrder(id: string, enabled = true) {
  return useQuery({
    queryKey: purchaseOrderKeys.detail(id),
    queryFn: ({ signal }) => getPurchaseOrder(id, signal),
    enabled,
  });
}

/** After any change: store the server's copy and refresh every PO list. */
function useOnSaved() {
  const queryClient = useQueryClient();
  return (order: PurchaseOrder) => {
    queryClient.setQueryData(purchaseOrderKeys.detail(order.id), order);
    return queryClient.invalidateQueries({ queryKey: ['purchase-orders', 'list'] });
  };
}

export function useCreatePurchaseOrder() {
  const onSaved = useOnSaved();
  return useMutation({
    mutationFn: (request: PurchaseOrderRequest) => createPurchaseOrder(request),
    onSuccess: onSaved,
  });
}

export function useUpdatePurchaseOrder(id: string) {
  const onSaved = useOnSaved();
  return useMutation({
    mutationFn: (request: PurchaseOrderRequest) => updatePurchaseOrder(id, request),
    onSuccess: onSaved,
  });
}

export function useIssuePurchaseOrder(id: string) {
  const onSaved = useOnSaved();
  return useMutation({ mutationFn: () => issuePurchaseOrder(id), onSuccess: onSaved });
}

export function useCancelPurchaseOrder(id: string) {
  const onSaved = useOnSaved();
  return useMutation({
    mutationFn: (reason: string) => cancelPurchaseOrder(id, reason),
    onSuccess: onSaved,
  });
}

export function useClosePurchaseOrder(id: string) {
  const onSaved = useOnSaved();
  return useMutation({
    mutationFn: (reason: string) => closePurchaseOrder(id, reason),
    onSuccess: onSaved,
  });
}

export function useDiscardPurchaseOrder(id: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => discardPurchaseOrder(id),
    onSuccess: () => {
      queryClient.removeQueries({ queryKey: purchaseOrderKeys.detail(id) });
      return queryClient.invalidateQueries({ queryKey: ['purchase-orders', 'list'] });
    },
  });
}
