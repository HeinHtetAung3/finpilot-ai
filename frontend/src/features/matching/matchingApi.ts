import { apiGet, apiPost } from '../../lib/apiClient';
import type { PageResponse } from '../../types/api';
import type {
  ApExceptionSummary,
  Explanation,
  MatchingResult,
  MatchingRunSummary,
} from '../../types/matching';

const invoice = (id: string) => `/api/v1/invoices/${encodeURIComponent(id)}`;

/** Runs the deterministic matching on a draft (clerks). Allow more than the default 5 s request timeout. */
export const runMatching = (invoiceId: string) =>
  apiPost<MatchingResult>(`${invoice(invoiceId)}/match`, undefined, { timeoutMs: 20_000 });

export const listMatchingRuns = (invoiceId: string, signal?: AbortSignal) =>
  apiGet<PageResponse<MatchingRunSummary>>(`${invoice(invoiceId)}/matching-results?size=50`, {
    signal,
  });

export const getMatchingResult = (runId: string, signal?: AbortSignal) =>
  apiGet<MatchingResult>(`/api/v1/matching-results/${encodeURIComponent(runId)}`, { signal });

/** Any identity; audited, changes nothing. The backend gives an AI 20 s before it uses the fixed wording. */
export const explainMatchingResult = (runId: string) =>
  apiPost<Explanation>(
    `/api/v1/matching-results/${encodeURIComponent(runId)}/explanation`,
    undefined,
    { timeoutMs: 30_000 },
  );

/** All exceptions of one invoice (open and resolved), newest first. */
export const listInvoiceExceptions = (invoiceId: string, signal?: AbortSignal) =>
  apiGet<PageResponse<ApExceptionSummary>>(
    `/api/v1/exceptions?status=ALL&invoiceId=${encodeURIComponent(invoiceId)}&size=50`,
    { signal },
  );
