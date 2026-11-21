import { apiGet, apiPost } from '../../lib/apiClient';
import type { PageResponse } from '../../types/api';
import type { ApException, ApExceptionSummary, ExceptionListParams } from '../../types/matching';

const BASE = '/api/v1/exceptions';

export function listExceptions(params: ExceptionListParams, signal?: AbortSignal) {
  const query = new URLSearchParams();
  if (params.status && params.status !== 'OPEN') query.set('status', params.status);
  if (params.code) query.set('code', params.code);
  if (params.page) query.set('page', String(params.page));
  const suffix = query.size > 0 ? `?${query}` : '';
  return apiGet<PageResponse<ApExceptionSummary>>(`${BASE}${suffix}`, { signal });
}

export const getException = (id: string, signal?: AbortSignal) =>
  apiGet<ApException>(`${BASE}/${encodeURIComponent(id)}`, { signal });

export const addExceptionNote = (id: string, note: string) =>
  apiPost<ApException>(`${BASE}/${encodeURIComponent(id)}/notes`, { note });
