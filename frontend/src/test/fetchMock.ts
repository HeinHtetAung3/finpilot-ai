import { vi } from 'vitest';

type Route = { status: number; body?: unknown; contentType?: string } | Error;

/**
 * Replaces global fetch with a small route table, so components can be tested without a running backend.
 * Keys are either `"<url>"` (any method) or `"<METHOD> <url>"` (takes precedence). Unlisted URLs return 404.
 */
export function mockFetch(routes: Record<string, Route>) {
  // Typed as `fetch` so tests can inspect both call arguments (input and init).
  const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;
    const method = (init?.method ?? 'GET').toUpperCase();
    const route = routes[`${method} ${url}`] ?? routes[url];
    if (route instanceof Error) throw route;
    if (!route) return new Response(null, { status: 404 });
    return new Response(route.body === undefined ? null : JSON.stringify(route.body), {
      status: route.status,
      headers: { 'Content-Type': route.contentType ?? 'application/json' },
    });
  });
  vi.stubGlobal('fetch', fetchMock);
  return fetchMock;
}

/** Headers of the n-th call (0-based) to the mock, as a plain object. */
export function requestHeaders(fetchMock: ReturnType<typeof mockFetch>, call: number) {
  return (fetchMock.mock.calls[call]?.[1]?.headers ?? {}) as Record<string, string>;
}
