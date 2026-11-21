import { StatusBadge } from '../../components/StatusBadge';
import type { InvoiceStatus, MatchStatus } from '../../types/invoice';
import { INVOICE_STATUS_DISPLAY, MATCH_STATUS_DISPLAY } from './invoiceStatus';

export function InvoiceStatusBadge({ status }: { status: InvoiceStatus }) {
  const { tone, label } = INVOICE_STATUS_DISPLAY[status];
  return <StatusBadge tone={tone} label={label} />;
}

export function MatchStatusBadge({ status }: { status: MatchStatus }) {
  const { tone, label } = MATCH_STATUS_DISPLAY[status];
  return <StatusBadge tone={tone} label={label} />;
}
