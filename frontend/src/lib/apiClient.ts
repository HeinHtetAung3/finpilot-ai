/**
 * Minimal typed HTTP client for the FinPilot API.
 *
 * - Same-origin relative URLs: Vite proxies `/api` in development, a reverse proxy does in production.
 * - Cookies are sent same-origin only (the session design arrives in Phase 2).
 * - Non-2xx responses become an {@link ApiError}, carrying the RFC 9457 problem body when present.
 * - Every request has a timeout so the UI never waits forever on an unreachable backend.
 */

export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  instance?: string;
  [extension: string]: unknown;
}

export class ApiError extends Error {
  readonly status: number;
  readonly problem?: ProblemDetail;

  constructor(status: number, message: string, problem?: ProblemDetail) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.problem = problem;
  }
}

/** The request never produced an HTTP response (backend down, proxy error, timeout, offline). */
export class NetworkError extends Error {
  constructor(message: string, options?: { cause?: unknown }) {
    super(message, options);
    this.name = 'NetworkError';
  }
}

export interface RequestOptions {
  signal?: AbortSignal;
  timeoutMs?: number;
  /** Extra request headers, e.g. `Idempotency-Key` for goods receipts. */
  headers?: Record<string, string>;
}

const DEFAULT_TIMEOUT_MS = 5000;
export const CSRF_HEADER = 'X-CSRF-Token';

/**
 * CSRF token for the current demo session. Held in memory only (never localStorage/cookies) and attached to
 * every state-changing request. The session cookie itself is HttpOnly and handled by the browser.
 */
let csrfToken: string | undefined;

export function setCsrfToken(token: string | undefined): void {
  csrfToken = token;
}

export function apiGet<T>(path: string, options: RequestOptions = {}): Promise<T> {
  return request<T>('GET', path, undefined, options);
}

export function apiPost<T>(path: string, body?: unknown, options: RequestOptions = {}): Promise<T> {
  return request<T>('POST', path, body, options);
}

/**
 * Multipart POST (file uploads). The browser sets the multipart boundary itself, so no Content-Type is sent here;
 * the CSRF header is attached like on every other state-changing request.
 */
export function apiPostForm<T>(
  path: string,
  form: FormData,
  options: RequestOptions = {},
): Promise<T> {
  return request<T>('POST', path, form, options);
}

export function apiPut<T>(path: string, body?: unknown, options: RequestOptions = {}): Promise<T> {
  return request<T>('PUT', path, body, options);
}

export function apiDelete<T = void>(path: string, options: RequestOptions = {}): Promise<T> {
  return request<T>('DELETE', path, undefined, options);
}

async function request<T>(
  method: 'GET' | 'POST' | 'PUT' | 'DELETE',
  path: string,
  body: unknown,
  options: RequestOptions,
): Promise<T> {
  const timeout = AbortSignal.timeout(options.timeoutMs ?? DEFAULT_TIMEOUT_MS);
  const signal = options.signal ? AbortSignal.any([options.signal, timeout]) : timeout;

  const headers: Record<string, string> = { Accept: 'application/json', ...options.headers };
  const isForm = body instanceof FormData;
  if (body !== undefined && !isForm) headers['Content-Type'] = 'application/json';
  if (method !== 'GET' && csrfToken) headers[CSRF_HEADER] = csrfToken;

  let response: Response;
  try {
    response = await fetch(path, {
      method,
      headers,
      body: body === undefined ? undefined : isForm ? body : JSON.stringify(body),
      credentials: 'same-origin',
      signal,
    });
  } catch (cause) {
    // Let caller-initiated cancellation propagate unchanged (e.g. component unmount).
    if (options.signal?.aborted) throw cause;
    throw new NetworkError(`Could not reach ${path}`, { cause });
  }

  if (!response.ok) {
    const problem = await readProblem(response);
    throw new ApiError(
      response.status,
      problem?.detail ?? `Request failed with status ${response.status}`,
      problem,
    );
  }

  if (response.status === 204) return undefined as T;
  return (await response.json()) as T;
}

async function readProblem(response: Response): Promise<ProblemDetail | undefined> {
  const contentType = response.headers.get('content-type') ?? '';
  if (!contentType.includes('json')) return undefined;
  try {
    return (await response.json()) as ProblemDetail;
  } catch {
    return undefined;
  }
}
