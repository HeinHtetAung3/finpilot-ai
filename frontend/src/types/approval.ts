import type { CurrencyCode } from './api';
import type { InvoiceStatus } from './invoice';
import type { MatchingResult } from './matching';

export type ApprovalStatus = 'PENDING' | 'APPROVED' | 'REJECTED';

/** Why the current identity may not decide a request (display hint; the server enforces the rules). */
export type DecisionBlock = 'DECIDED' | 'NOT_APPROVER' | 'OWN_SUBMISSION' | 'ASSIGNED_TO_OTHER';

export interface ApprovalActor {
  id: string;
  displayName: string;
  title: string | null;
}

export interface ApprovalInvoice {
  id: string;
  reference: string;
  status: InvoiceStatus;
  revision: number;
  supplierName: string | null;
  supplierInvoiceNumber: string;
  currency: CurrencyCode;
  totalAmount: string;
  invoiceDate: string;
  dueDate: string | null;
}

export interface ApprovalDecision {
  decision: 'APPROVED' | 'REJECTED';
  decidedBy: ApprovalActor;
  /** Rejection reason or optional approval comment. */
  reason: string | null;
  decidedAt: string;
}

interface ApprovalBase {
  id: string;
  status: ApprovalStatus;
  invoice: ApprovalInvoice;
  invoiceRevision: number;
  submittedBy: ApprovalActor;
  assignedApprover: ApprovalActor | null;
  submittedAt: string;
  decidedAt: string | null;
  decision: ApprovalDecision | null;
  canDecide: boolean;
  blockedReason: DecisionBlock | null;
}

/** Mirrors backend `ApprovalSummaryResponse`. */
export interface ApprovalSummary extends ApprovalBase {
  matchingRunId: string;
}

/** Mirrors backend `ApprovalRequestResponse`: the request with the matching run frozen at submission. */
export interface ApprovalRequest extends ApprovalBase {
  evidence: MatchingResult;
}

export interface ApprovalListParams {
  status?: ApprovalStatus | 'ALL';
  page?: number;
}
