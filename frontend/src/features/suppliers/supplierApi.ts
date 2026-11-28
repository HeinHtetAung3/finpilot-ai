import { apiGet, apiPost, apiPut } from '../../lib/apiClient';
import type { PageResponse } from '../../types/api';
import type {
  CreateSupplierRequest,
  Supplier,
  SupplierListParams,
  UpdateSupplierRequest,
} from '../../types/supplier';

const BASE = '/api/v1/suppliers';

export function listSuppliers(params: SupplierListParams, signal?: AbortSignal) {
  const query = new URLSearchParams();
  if (params.q) query.set('q', params.q);
  if (params.status) query.set('status', params.status);
  if (params.currency) query.set('currency', params.currency);
  if (params.page) query.set('page', String(params.page));
  if (params.size) query.set('size', String(params.size));
  if (params.sort) query.set('sort', params.sort);
  const suffix = query.size > 0 ? `?${query}` : '';
  return apiGet<PageResponse<Supplier>>(`${BASE}${suffix}`, { signal });
}

export const getSupplier = (id: string, signal?: AbortSignal) =>
  apiGet<Supplier>(`${BASE}/${encodeURIComponent(id)}`, { signal });

export const createSupplier = (request: CreateSupplierRequest) => apiPost<Supplier>(BASE, request);

export const updateSupplier = (id: string, request: UpdateSupplierRequest) =>
  apiPut<Supplier>(`${BASE}/${encodeURIComponent(id)}`, request);

export const changeSupplierStatus = (id: string, action: 'deactivate' | 'reactivate') =>
  apiPost<Supplier>(`${BASE}/${encodeURIComponent(id)}/${action}`);
