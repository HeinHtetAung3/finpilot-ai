import type { PurchaseOrderStatus } from './purchaseOrder';

/** Quantities are fixed-scale decimal strings (`"6.000"`), never JavaScript numbers. */
export interface OrderRef {
  id: string;
  poNumber: string;
}

/** Mirrors backend `GoodsReceiptSummaryResponse`. */
export interface GoodsReceiptSummary {
  id: string;
  receiptNumber: string;
  purchaseOrder: OrderRef;
  receivedDate: string;
  lineCount: number;
  createdAt: string;
}

export interface GoodsReceiptLine {
  id: string;
  purchaseOrderItemId: string;
  lineNumber: number;
  description: string;
  unitOfMeasure: string;
  quantityReceived: string;
}

/** Mirrors backend `GoodsReceiptResponse`. */
export interface GoodsReceipt {
  id: string;
  receiptNumber: string;
  purchaseOrder: OrderRef;
  receivedDate: string;
  notes: string | null;
  lines: GoodsReceiptLine[];
  createdAt: string;
}

export interface LineProgress {
  purchaseOrderItemId: string;
  lineNumber: number;
  description: string;
  unitOfMeasure: string;
  quantityOrdered: string;
  quantityReceived: string;
  quantityRemaining: string;
}

/** Mirrors backend `OrderReceivingResponse` (`GET /purchase-orders/{id}/receipts`). */
export interface OrderReceiving {
  purchaseOrderId: string;
  poNumber: string;
  status: PurchaseOrderStatus;
  lines: LineProgress[];
  receipts: GoodsReceiptSummary[];
}

export interface PostGoodsReceiptRequest {
  receivedDate: string;
  notes: string | null;
  lines: { purchaseOrderItemId: string; quantity: string }[];
}

export interface GoodsReceiptListParams {
  from?: string;
  to?: string;
  page?: number;
}
