import { vi } from 'vitest';

type Route = { status: number; body?: unknown; contentType?: string } | Error;

/**
 * Replaces global fetch with a small URL → response table, so components can be tested
 * without a running backend. Unlisted URLs return 404.
 */
export function mockFetch(routes: Record<string, Route>) {
  // Typed as `fetch` so tests can inspect both call arguments (input and init).
  const fetchMock = vi.fn<typeof fetch>(async (input) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;
    const route = routes[url];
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
