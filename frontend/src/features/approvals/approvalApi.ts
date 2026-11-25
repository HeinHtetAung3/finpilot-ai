import { ApiError, apiGet, apiPost } from '../../lib/apiClient';
import type { PageResponse } from '../../types/api';
import type { ApprovalListParams, ApprovalRequest, ApprovalSummary } from '../../types/approval';
import type { Invoice } from '../../types/invoice';
import type { MatchingResult } from '../../types/matching';

const BASE = '/api/v1/approval-requests';
const request = (id: string) => `${BASE}/${encodeURIComponent(id)}`;
const invoice = (id: string) => `/api/v1/invoices/${encodeURIComponent(id)}`;

export function listApprovals(params: ApprovalListParams, signal?: AbortSignal) {
  const query = new URLSearchParams();
  if (params.status && params.status !== 'PENDING') query.set('status', params.status);
  if (params.page) query.set('page', String(params.page));
  const suffix = query.size > 0 ? `?${query}` : '';
  return apiGet<PageResponse<ApprovalSummary>>(`${BASE}${suffix}`, { signal });
}

/** Every request of one invoice (one per submitted revision), oldest first. */
export const listInvoiceApprovals = (invoiceId: string, signal?: AbortSignal) =>
  apiGet<PageResponse<ApprovalSummary>>(
    `${BASE}?status=ALL&invoiceId=${encodeURIComponent(invoiceId)}&size=50`,
    { signal },
  );

export const getApproval = (id: string, signal?: AbortSignal) =>
  apiGet<ApprovalRequest>(request(id), { signal });

/** Re-runs matching on the server, so allow more than the default 5 s request timeout. */
export const submitInvoice = (invoiceId: string, assignedApproverId?: string) =>
  apiPost<ApprovalRequest>(
    `${invoice(invoiceId)}/submit`,
    assignedApproverId ? { assignedApproverId } : undefined,
    { timeoutMs: 20_000 },
  );

export const approveRequest = (id: string, comment?: string) =>
  apiPost<ApprovalRequest>(`${request(id)}/approve`, comment ? { comment } : undefined);

export const rejectRequest = (id: string, reason: string) =>
  apiPost<ApprovalRequest>(`${request(id)}/reject`, { reason });

export const reviseInvoice = (invoiceId: string) =>
  apiPost<Invoice>(`${invoice(invoiceId)}/revise`);

export const markPaymentReady = (invoiceId: string) =>
  apiPost<Invoice>(`${invoice(invoiceId)}/payment-ready`);

/** The matching run that blocked a submission (422 `MATCHING_FAILED` / `OPEN_EXCEPTIONS`), if that is the error. */
export function blockingResult(error: unknown): MatchingResult | undefined {
  if (!(error instanceof ApiError) || error.status !== 422) return undefined;
  return error.problem?.matchingResult as MatchingResult | undefined;
}
