import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch } from '../test/fetchMock';
import {
  ApiError,
  apiDelete,
  apiGet,
  apiPost,
  apiPostForm,
  NetworkError,
  setCsrfToken,
} from './apiClient';

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('apiGet', () => {
  it('returns the parsed JSON body for 2xx responses', async () => {
    mockFetch({ '/api/v1/thing': { status: 200, body: { value: 42 } } });

    await expect(apiGet<{ value: number }>('/api/v1/thing')).resolves.toEqual({ value: 42 });
  });

  it('sends a same-origin JSON GET request', async () => {
    const fetchMock = mockFetch({ '/api/v1/thing': { status: 200, body: {} } });

    await apiGet('/api/v1/thing');

    const init = fetchMock.mock.calls[0][1] as RequestInit;
    expect(init.method).toBe('GET');
    expect(init.credentials).toBe('same-origin');
    expect(init.headers).toEqual({ Accept: 'application/json' });
    expect(init.signal).toBeInstanceOf(AbortSignal);
  });

  it('throws ApiError carrying the RFC 9457 problem body for non-2xx responses', async () => {
    mockFetch({
      '/api/v1/thing': {
        status: 403,
        contentType: 'application/problem+json',
        body: {
          status: 403,
          title: 'Forbidden',
          detail: 'You are not allowed to perform this action.',
        },
      },
    });

    const error = await apiGet('/api/v1/thing').catch((e: unknown) => e);

    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).status).toBe(403);
    expect((error as ApiError).message).toBe('You are not allowed to perform this action.');
    expect((error as ApiError).problem?.title).toBe('Forbidden');
  });

  it('throws ApiError with a generic message when the error body is not JSON', async () => {
    mockFetch({ '/api/v1/thing': { status: 502, body: 'Bad gateway', contentType: 'text/plain' } });

    await expect(apiGet('/api/v1/thing')).rejects.toMatchObject({
      name: 'ApiError',
      status: 502,
      message: 'Request failed with status 502',
    });
  });

  it('attaches the in-memory CSRF token and JSON body to state-changing requests only', async () => {
    const fetchMock = mockFetch({
      'POST /api/v1/thing': { status: 201, body: { ok: true } },
      'GET /api/v1/thing': { status: 200, body: {} },
    });
    setCsrfToken('csrf-123');
    try {
      await apiPost('/api/v1/thing', { name: 'x' });
      await apiGet('/api/v1/thing');
    } finally {
      setCsrfToken(undefined);
    }

    const [, postInit] = fetchMock.mock.calls[0];
    expect(postInit?.headers).toEqual({
      Accept: 'application/json',
      'Content-Type': 'application/json',
      'X-CSRF-Token': 'csrf-123',
    });
    expect(postInit?.body).toBe('{"name":"x"}');
    expect(fetchMock.mock.calls[1][1]?.headers).toEqual({ Accept: 'application/json' });
  });

  it('sends multipart uploads as FormData with the CSRF token and without a JSON content type', async () => {
    const fetchMock = mockFetch({ 'POST /api/v1/upload': { status: 201, body: { id: 'd1' } } });
    const form = new FormData();
    form.append('file', new File(['%PDF-1.4'], 'a.pdf', { type: 'application/pdf' }));
    setCsrfToken('csrf-123');
    try {
      await apiPostForm('/api/v1/upload', form);
    } finally {
      setCsrfToken(undefined);
    }

    const [, init] = fetchMock.mock.calls[0];
    expect(init?.body).toBe(form);
    // The browser adds "multipart/form-data; boundary=…" itself.
    expect(init?.headers).toEqual({ Accept: 'application/json', 'X-CSRF-Token': 'csrf-123' });
  });

  it('returns undefined for 204 No Content', async () => {
    mockFetch({ 'DELETE /api/v1/thing': { status: 204 } });

    await expect(apiDelete('/api/v1/thing')).resolves.toBeUndefined();
  });

  it('wraps transport failures in NetworkError', async () => {
    mockFetch({ '/api/v1/thing': new TypeError('Failed to fetch') });

    await expect(apiGet('/api/v1/thing')).rejects.toBeInstanceOf(NetworkError);
  });
});
