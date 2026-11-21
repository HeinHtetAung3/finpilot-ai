import type { CurrencyCode } from './api';

/** Mirrors backend `InvoiceStatus` (Flyway V8 `ck_invoices_status`). */
export const INVOICE_STATUSES = [
  'DRAFT',
  'PENDING_APPROVAL',
  'APPROVED',
  'REJECTED',
  'PAYMENT_READY',
] as const;
export type InvoiceStatus = (typeof INVOICE_STATUSES)[number];

/** Mirrors backend `MatchStatus` (latest deterministic matching result, decision D-G2). */
export const MATCH_STATUSES = ['NOT_RUN', 'MATCHED', 'EXCEPTION', 'OUTDATED'] as const;
export type MatchStatus = (typeof MATCH_STATUSES)[number];

export interface InvoiceSupplierRef {
  id: string;
  supplierCode: string;
  name: string;
  status: 'ACTIVE' | 'INACTIVE';
}

export interface InvoiceOrderRef {
  id: string;
  poNumber: string;
}

/** Mirrors backend `InvoiceSummaryResponse`; amounts are fixed-scale decimal strings. */
export interface InvoiceSummary {
  id: string;
  reference: string;
  supplier: InvoiceSupplierRef;
  purchaseOrder: InvoiceOrderRef | null;
  invoiceNumber: string;
  invoiceDate: string;
  dueDate: string | null;
  currency: CurrencyCode;
  totalAmount: string;
  status: InvoiceStatus;
  matchStatus: MatchStatus;
  lineCount: number;
  createdAt: string;
}

export interface InvoiceLine {
  id: string;
  lineNumber: number;
  purchaseOrderLine: {
    id: string;
    purchaseOrderId: string;
    lineNumber: number;
    description: string;
  } | null;
  description: string;
  quantity: string;
  unitPrice: string;
  lineAmount: string;
}

/** Mirrors backend `DocumentResponse`: metadata only; bytes come from the scoped content/preview URLs. */
export interface InvoiceDocument {
  id: string;
  filename: string;
  mediaType: 'application/pdf' | 'image/png' | 'image/jpeg';
  sizeBytes: number;
  uploadedAt: string;
}

/** Mirrors backend `InvoiceResponse`. Header amounts are as printed; `linesTotal` is Σ server line amounts. */
export interface Invoice {
  id: string;
  reference: string;
  supplier: InvoiceSupplierRef;
  purchaseOrder: InvoiceOrderRef | null;
  invoiceNumber: string;
  invoiceDate: string;
  dueDate: string | null;
  currency: CurrencyCode;
  subtotalAmount: string;
  taxAmount: string;
  totalAmount: string;
  linesTotal: string;
  status: InvoiceStatus;
  matchStatus: MatchStatus;
  source: 'MANUAL' | 'AI_EXTRACTION';
  revision: number;
  notes: string | null;
  lines: InvoiceLine[];
  possibleDuplicates: { id: string; reference: string; status: InvoiceStatus }[];
  documents: InvoiceDocument[];
  version: number;
  paymentReadyAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface InvoiceRequest {
  supplierId: string;
  purchaseOrderId: string | null;
  invoiceNumber: string;
  invoiceDate: string;
  dueDate: string | null;
  currency: CurrencyCode;
  subtotalAmount: string;
  taxAmount: string;
  totalAmount: string;
  notes: string | null;
  lines: {
    purchaseOrderItemId: string | null;
    description: string;
    quantity: string;
    unitPrice: string;
  }[];
  version?: number;
}

export interface InvoiceHistoryEntry {
  occurredAt: string;
  action: string;
  summary: string;
  actorDisplayName: string;
  actorRoles: string;
  changes: Record<string, { from: string | null; to: string | null }>;
}

export interface InvoiceListParams {
  q?: string;
  status?: InvoiceStatus;
  matchStatus?: MatchStatus;
  supplierId?: string;
  page?: number;
}
