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
}

const DEFAULT_TIMEOUT_MS = 5000;

export async function apiGet<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const timeout = AbortSignal.timeout(options.timeoutMs ?? DEFAULT_TIMEOUT_MS);
  const signal = options.signal ? AbortSignal.any([options.signal, timeout]) : timeout;

  let response: Response;
  try {
    response = await fetch(path, {
      method: 'GET',
      headers: { Accept: 'application/json' },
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
