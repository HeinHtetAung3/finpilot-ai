import type { StatusTone } from '../../components/StatusBadge';
import { describeApiError, problemCode } from '../../lib/problems';
import type { ApprovalActor, ApprovalStatus, DecisionBlock } from '../../types/approval';

export const APPROVAL_STATUS_DISPLAY: Record<ApprovalStatus, { label: string; tone: StatusTone }> =
  {
    PENDING: { label: 'Pending', tone: 'info' },
    APPROVED: { label: 'Approved', tone: 'up' },
    REJECTED: { label: 'Rejected', tone: 'down' },
  };

/** Short queue hint: why the current identity cannot decide this request. */
export const BLOCK_HINTS: Record<Exclude<DecisionBlock, 'DECIDED'>, string> = {
  NOT_APPROVER: 'Needs an approver identity',
  OWN_SUBMISSION: 'You submitted this; another approver must decide',
  ASSIGNED_TO_OTHER: 'Assigned to another approver',
};

/** User-facing message for workflow errors (submit, decide, revise, payment-ready). */
export function describeApprovalError(error: unknown): string {
  switch (problemCode(error)) {
    case 'SELF_APPROVAL_NOT_ALLOWED':
      return 'Maker-checker: you submitted this invoice. Another approver must decide.';
    case 'NOT_ASSIGNED_APPROVER':
      return 'This request is assigned to another approver.';
    case 'INVALID_STATE':
      return 'This was already changed by someone else. The current state is shown now.';
    case 'INVALID_APPROVER':
      return 'The chosen approver cannot decide this invoice. Choose someone else.';
    case 'DUPLICATE_INVOICE':
      return 'Another submitted invoice of this supplier already has this number.';
    case 'CONCURRENT_CHANGE':
      return 'The invoice changed while matching started. Submit again.';
    default:
      return describeApiError(error);
  }
}

export const actorLabel = (actor: ApprovalActor) =>
  actor.title ? `${actor.displayName} (${actor.title})` : actor.displayName;
