import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch } from '../test/fetchMock';
import { ApiError, apiGet, NetworkError } from './apiClient';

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

  it('wraps transport failures in NetworkError', async () => {
    mockFetch({ '/api/v1/thing': new TypeError('Failed to fetch') });

    await expect(apiGet('/api/v1/thing')).rejects.toBeInstanceOf(NetworkError);
  });
});
