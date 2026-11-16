import { ApiError } from './apiClient';

export interface FieldViolation {
  field: string;
  message: string;
}

/** The stable `code` of an RFC 9457 problem response (e.g. `VERSION_CONFLICT`), if any. */
export function problemCode(error: unknown): string | undefined {
  if (!(error instanceof ApiError)) return undefined;
  const code = error.problem?.code;
  return typeof code === 'string' ? code : undefined;
}

/** Field-level validation errors from a 400 problem response (`errors: [{ field, message }]`). */
export function fieldViolations(error: unknown): FieldViolation[] {
  if (!(error instanceof ApiError)) return [];
  const errors = error.problem?.errors;
  return Array.isArray(errors)
    ? errors.filter(
        (e): e is FieldViolation =>
          typeof e === 'object' && e !== null && 'field' in e && 'message' in e,
      )
    : [];
}

/** A short, user-facing message for common API failures; callers handle feature-specific codes first. */
export function describeApiError(error: unknown): string {
  if (error instanceof ApiError) {
    switch (error.status) {
      case 401:
        return 'Your demo session has ended. Start a new demo to continue.';
      case 403:
        return 'Your current identity is not allowed to do this. Switch identity in the header and try again.';
      case 404:
        return 'This record was not found. It may not exist in your workspace.';
      case 429:
        return 'Too many requests. Please wait a moment and try again.';
      default:
        if (error.status >= 500) return 'Something went wrong on the server. Please try again.';
        return error.message;
    }
  }
  return 'The server could not be reached. Check your connection and try again.';
}
