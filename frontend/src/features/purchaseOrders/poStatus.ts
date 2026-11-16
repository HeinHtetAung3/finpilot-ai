import type { StatusTone } from '../../components/StatusBadge';
import type { PurchaseOrderStatus } from '../../types/purchaseOrder';

export const PO_STATUS_DISPLAY: Record<PurchaseOrderStatus, { label: string; tone: StatusTone }> = {
  DRAFT: { label: 'Draft', tone: 'neutral' },
  ISSUED: { label: 'Issued', tone: 'info' },
  PARTIALLY_RECEIVED: { label: 'Partially received', tone: 'warn' },
  RECEIVED: { label: 'Received', tone: 'up' },
  CLOSED: { label: 'Closed', tone: 'neutral' },
  CANCELLED: { label: 'Cancelled', tone: 'down' },
};

export const poStatusLabel = (status: PurchaseOrderStatus) => PO_STATUS_DISPLAY[status].label;
