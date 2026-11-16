import { StatusBadge } from '../../components/StatusBadge';
import type { PurchaseOrderStatus } from '../../types/purchaseOrder';
import { PO_STATUS_DISPLAY } from './poStatus';

export function PoStatusBadge({ status }: { status: PurchaseOrderStatus }) {
  const { tone, label } = PO_STATUS_DISPLAY[status];
  return <StatusBadge tone={tone} label={label} />;
}
