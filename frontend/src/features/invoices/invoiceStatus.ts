import type { StatusTone } from '../../components/StatusBadge';
import type { InvoiceStatus, MatchStatus } from '../../types/invoice';

export const INVOICE_STATUS_DISPLAY: Record<InvoiceStatus, { label: string; tone: StatusTone }> = {
  DRAFT: { label: 'Draft', tone: 'neutral' },
  PENDING_APPROVAL: { label: 'Pending approval', tone: 'info' },
  APPROVED: { label: 'Approved', tone: 'up' },
  REJECTED: { label: 'Rejected', tone: 'down' },
  PAYMENT_READY: { label: 'Payment-ready', tone: 'up' },
};

export const MATCH_STATUS_DISPLAY: Record<MatchStatus, { label: string; tone: StatusTone }> = {
  NOT_RUN: { label: 'Not matched yet', tone: 'neutral' },
  MATCHED: { label: 'Matched', tone: 'up' },
  EXCEPTION: { label: 'Exception', tone: 'down' },
  OUTDATED: { label: 'Match outdated', tone: 'warn' },
};
