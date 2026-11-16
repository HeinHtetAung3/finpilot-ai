import type { CurrencyCode } from './api';

/** Mirrors backend `PurchaseOrderStatus` (Flyway V5 `ck_purchase_orders_status`). */
export const PO_STATUSES = [
  'DRAFT',
  'ISSUED',
  'PARTIALLY_RECEIVED',
  'RECEIVED',
  'CLOSED',
  'CANCELLED',
] as const;

export type PurchaseOrderStatus = (typeof PO_STATUSES)[number];

export interface SupplierRef {
  id: string;
  supplierCode: string;
  name: string;
  status: 'ACTIVE' | 'INACTIVE';
}

/**
 * Mirrors backend `PurchaseOrderSummaryResponse`. Money and quantities are decimal **strings** with a fixed scale
 * (`"1250.00"`), never JavaScript numbers.
 */
export interface PurchaseOrderSummary {
  id: string;
  poNumber: string;
  supplier: SupplierRef;
  currency: CurrencyCode;
  orderDate: string;
  expectedDeliveryDate: string | null;
  status: PurchaseOrderStatus;
  totalAmount: string;
  lineCount: number;
  createdAt: string;
}

export interface PurchaseOrderLine {
  id: string;
  lineNumber: number;
  itemCode: string | null;
  description: string;
  quantity: string;
  unitOfMeasure: string;
  unitPrice: string;
  lineAmount: string;
}

/** Mirrors backend `PurchaseOrderResponse`. */
export interface PurchaseOrder {
  id: string;
  poNumber: string;
  supplier: SupplierRef;
  currency: CurrencyCode;
  orderDate: string;
  expectedDeliveryDate: string | null;
  status: PurchaseOrderStatus;
  notes: string | null;
  totalAmount: string;
  lines: PurchaseOrderLine[];
  version: number;
  issuedAt: string | null;
  cancelledAt: string | null;
  cancelReason: string | null;
  closedAt: string | null;
  closeReason: string | null;
  createdAt: string;
  updatedAt: string;
}

/** A line as sent by the client: no line number or amount (the server assigns and computes them). */
export interface PurchaseOrderLineRequest {
  itemCode: string | null;
  description: string;
  quantity: string;
  unitOfMeasure: string;
  unitPrice: string;
}

export interface PurchaseOrderRequest {
  supplierId: string;
  currency: CurrencyCode;
  orderDate: string;
  expectedDeliveryDate: string | null;
  notes: string | null;
  lines: PurchaseOrderLineRequest[];
  /** Required on update (optimistic locking); omitted on create. */
  version?: number;
}

export interface PurchaseOrderListParams {
  q?: string;
  status?: PurchaseOrderStatus;
  supplierId?: string;
  page?: number;
}
