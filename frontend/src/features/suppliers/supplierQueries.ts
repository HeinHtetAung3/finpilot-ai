import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';

import type {
  CreateSupplierRequest,
  Supplier,
  SupplierListParams,
  UpdateSupplierRequest,
} from '../../types/supplier';
import {
  changeSupplierStatus,
  createSupplier,
  getSupplier,
  listSuppliers,
  updateSupplier,
} from './supplierApi';

export const supplierKeys = {
  all: ['suppliers'] as const,
  list: (params: SupplierListParams) => ['suppliers', 'list', params] as const,
  detail: (id: string) => ['suppliers', 'detail', id] as const,
};

/** Paged list; keeps the previous page on screen while the next one loads (no flicker when paging or filtering). */
export function useSuppliers(params: SupplierListParams) {
  return useQuery({
    queryKey: supplierKeys.list(params),
    queryFn: ({ signal }) => listSuppliers(params, signal),
    placeholderData: keepPreviousData,
  });
}

export function useSupplier(id: string) {
  return useQuery({
    queryKey: supplierKeys.detail(id),
    queryFn: ({ signal }) => getSupplier(id, signal),
  });
}

/** After any change: store the server's version of the supplier and refresh every supplier list. */
function useOnSupplierSaved() {
  const queryClient = useQueryClient();
  return (supplier: Supplier) => {
    queryClient.setQueryData(supplierKeys.detail(supplier.id), supplier);
    return queryClient.invalidateQueries({ queryKey: ['suppliers', 'list'] });
  };
}

export function useCreateSupplier() {
  const onSaved = useOnSupplierSaved();
  return useMutation({
    mutationFn: (request: CreateSupplierRequest) => createSupplier(request),
    onSuccess: onSaved,
  });
}

export function useUpdateSupplier(id: string) {
  const onSaved = useOnSupplierSaved();
  return useMutation({
    mutationFn: (request: UpdateSupplierRequest) => updateSupplier(id, request),
    onSuccess: onSaved,
  });
}

export function useChangeSupplierStatus(id: string) {
  const onSaved = useOnSupplierSaved();
  return useMutation({
    mutationFn: (action: 'deactivate' | 'reactivate') => changeSupplierStatus(id, action),
    onSuccess: onSaved,
  });
}
