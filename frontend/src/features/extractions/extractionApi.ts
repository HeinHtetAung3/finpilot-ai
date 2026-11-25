import { apiGet, apiPost, apiPostForm } from '../../lib/apiClient';
import type { PageResponse } from '../../types/api';
import type { Extraction, ExtractionOptions } from '../../types/extraction';
import type { InvoiceRequest } from '../../types/invoice';

const BASE = '/api/v1/extractions';
const one = (id: string) => `${BASE}/${encodeURIComponent(id)}`;
/** The server gives up reading after 20 s; leave room for the upload itself. */
const READING = { timeoutMs: 60_000 };

export const getExtractionOptions = (signal?: AbortSignal) =>
  apiGet<ExtractionOptions>(`${BASE}/options`, { signal });

export const listExtractions = (page: number, signal?: AbortSignal) =>
  apiGet<PageResponse<Extraction>>(page > 0 ? `${BASE}?page=${page}` : BASE, { signal });

export const getExtraction = (id: string, signal?: AbortSignal) =>
  apiGet<Extraction>(one(id), { signal });

export function startExtraction(file: File) {
  const form = new FormData();
  form.append('file', file);
  return apiPostForm<Extraction>(BASE, form, READING);
}

export const startSampleExtraction = (sampleId: string) =>
  apiPost<Extraction>(`${BASE}/samples/${encodeURIComponent(sampleId)}`, undefined, READING);

export const confirmExtraction = (id: string, request: InvoiceRequest) =>
  apiPost<Extraction>(`${one(id)}/confirm`, request, { timeoutMs: 20_000 });

export const discardExtraction = (id: string) => apiPost<Extraction>(`${one(id)}/discard`);

export const extractionPreviewUrl = (id: string) => `${one(id)}/preview`;
