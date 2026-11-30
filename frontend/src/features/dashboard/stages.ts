import type { StageKey } from '../../types/workQueue';

export type Section = 'Procurement' | 'Payables' | 'Approvals';

/**
 * How each kind of waiting work reads and where its next step is. The server only sends keys and figures, so page
 * addresses and wording live here, next to the pages they point to.
 */
export const STAGES: Record<
  StageKey,
  { section: Section; title: string; hint: string; action: string; to: string }
> = {
  PURCHASE_ORDERS_TO_ISSUE: {
    section: 'Procurement',
    title: 'Purchase orders to issue',
    hint: 'Drafts not yet sent to the supplier',
    action: 'Issue',
    to: '/app/purchase-orders?status=DRAFT',
  },
  READINGS_TO_CHECK: {
    section: 'Payables',
    title: 'Document readings to check',
    hint: 'Read, but not yet confirmed or discarded',
    action: 'Review',
    to: '/app/extractions',
  },
  INVOICES_TO_MATCH: {
    section: 'Payables',
    title: 'Invoices to match',
    hint: 'Drafts never matched, or changed since',
    action: 'Match',
    to: '/app/matching',
  },
  INVOICES_BLOCKED: {
    section: 'Payables',
    title: 'Invoices blocked by exceptions',
    hint: 'Correct the data, then match again',
    action: 'Fix',
    to: '/app/exceptions',
  },
  INVOICES_TO_SUBMIT: {
    section: 'Payables',
    title: 'Invoices ready to submit',
    hint: 'Matched drafts waiting to be submitted for approval',
    action: 'Submit',
    to: '/app/invoices?status=DRAFT&matchStatus=MATCHED',
  },
  INVOICES_TO_REVISE: {
    section: 'Payables',
    title: 'Rejected invoices to revise',
    hint: 'Read the reason, correct and submit again',
    action: 'Revise',
    to: '/app/invoices?status=REJECTED',
  },
  INVOICES_TO_HAND_OVER: {
    section: 'Payables',
    title: 'Approved invoices to hand over',
    hint: 'Mark them payment-ready (the demo never pays)',
    action: 'Hand over',
    to: '/app/invoices?status=APPROVED',
  },
  APPROVALS_TO_DECIDE: {
    section: 'Approvals',
    title: 'Approval requests to decide',
    hint: 'Submitted by someone else, not assigned to another approver',
    action: 'Review',
    to: '/app/approvals',
  },
};

export const SECTIONS: Section[] = ['Procurement', 'Payables', 'Approvals'];

/** The page of the record a task is about. */
export function taskPath(kind: StageKey, recordId: string): string {
  const id = encodeURIComponent(recordId);
  switch (kind) {
    case 'PURCHASE_ORDERS_TO_ISSUE':
      return `/app/purchase-orders/${id}`;
    case 'READINGS_TO_CHECK':
      return `/app/extractions/${id}`;
    case 'APPROVALS_TO_DECIDE':
      return `/app/approvals/${id}`;
    default:
      return `/app/invoices/${id}`;
  }
}

/**
 * Calendar days since an ISO instant, in the visitor's time zone: 0 = today, 1 = yesterday. Calendar days, not
 * 24-hour periods, so the age always agrees with the date shown next to it.
 */
export function daysSince(iso: string, now: Date): number {
  const day = (d: Date) => Date.UTC(d.getFullYear(), d.getMonth(), d.getDate());
  return Math.max(0, Math.round((day(now) - day(new Date(iso))) / 86_400_000));
}
