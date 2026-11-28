import type { DiscrepancyCode } from './matching';

/**
 * Mirrors backend `ReportService.Report` (api-design §3.13): invoices dated in `from`..`to` (ISO dates, inclusive),
 * current statuses, amounts as fixed-scale strings per currency.
 */
export interface Report {
  from: string;
  to: string;
  totalsByCurrency: { currency: string; invoices: number; totalAmount: string }[];
  status: {
    draft: number;
    pendingApproval: number;
    approved: number;
    rejected: number;
    paymentReady: number;
  };
  /** `notMatched`: never run or outdated. */
  matching: { matched: number; exception: number; notMatched: number };
  exceptionsByReason: { code: DiscrepancyCode; raised: number; open: number }[];
  /** Rejected invoices left out; per supplier and currency, largest first, at most 10. */
  suppliers: {
    supplierId: string;
    supplierCode: string;
    supplierName: string;
    currency: string;
    invoices: number;
    totalAmount: string;
  }[];
  /** Submission to decision in whole minutes; null when nothing was decided. */
  approvals: {
    decided: number;
    pending: number;
    averageMinutes: number | null;
    longestMinutes: number | null;
  };
}
