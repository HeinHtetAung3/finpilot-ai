import { CURRENCIES, type CurrencyCode } from '../../types/api';
import type { ExtractedField, Extraction } from '../../types/extraction';
import type { PurchaseOrder, PurchaseOrderSummary } from '../../types/purchaseOrder';
import type { Supplier } from '../../types/supplier';
import { BILLABLE } from '../purchaseOrders/poStatus';
import { EMPTY_INVOICE_LINE, type InvoiceFormValues } from '../invoices/invoiceSchema';

const HEADER_LABELS: Record<string, string> = {
  supplierName: 'Supplier',
  purchaseOrderNumber: 'Purchase order',
  invoiceNumber: 'Invoice number',
  invoiceDate: 'Invoice date',
  dueDate: 'Due date',
  currency: 'Currency',
  subtotalAmount: 'Subtotal',
  taxAmount: 'Tax',
  totalAmount: 'Total',
};
const LINE_LABELS: Record<string, string> = {
  description: 'description',
  quantity: 'quantity',
  unitPrice: 'unit price',
};
const LINE_PATH = /^lines\[(\d+)\]\.(\w+)$/;

/** `lines[0].quantity` → "Line 1 quantity". */
export function fieldLabel(path: string): string {
  const line = LINE_PATH.exec(path);
  return line
    ? `Line ${Number(line[1]) + 1} ${LINE_LABELS[line[2]] ?? line[2]}`
    : (HEADER_LABELS[path] ?? path);
}

/** The form input that holds a read value (`supplierName` → `supplierId`, `lines[0].quantity` → `lines.0.quantity`). */
export function formPath(path: string): string {
  if (path === 'supplierName') return 'supplierId';
  if (path === 'purchaseOrderNumber') return 'purchaseOrderId';
  return path.replace(/\[(\d+)\]/, '.$1');
}

/** Values the reviewer must compare with the document before confirming. */
export const needsCheck = (field: ExtractedField) =>
  field.confidenceLevel === 'LOW' || field.confidenceLevel === 'UNKNOWN';

const sameText = (a: string, b: string) => a.trim().toLowerCase() === b.trim().toLowerCase();

/** Only an exact name (any case) links a supplier: a wrong guess would be worse than an empty field. */
export function findSupplier(suppliers: Supplier[], name: string | null): Supplier | undefined {
  return name === null ? undefined : suppliers.find((s) => sameText(s.name, name));
}

/** Only a billable order with exactly this number, as in the form's own list. */
export function findOrder(
  orders: PurchaseOrderSummary[],
  number: string | null,
): PurchaseOrderSummary | undefined {
  return number === null
    ? undefined
    : orders.find((o) => BILLABLE.has(o.status) && sameText(o.poNumber, number));
}

export const valueOf = (extraction: Extraction, path: string): string | null =>
  extraction.fields.find((f) => f.path === path)?.value ?? null;

/**
 * The invoice form filled with what was read. Missing values stay empty for the human; supplier, order and order lines
 * are linked only on exact matches with this workspace's records.
 */
export function toFormValues(
  extraction: Extraction,
  supplier: Supplier | undefined,
  order: PurchaseOrder | undefined,
): InvoiceFormValues {
  const text = (path: string) => valueOf(extraction, path) ?? '';
  const currency = valueOf(extraction, 'currency');
  const lineCount = extraction.fields.reduce((count, f) => {
    const match = LINE_PATH.exec(f.path);
    return match ? Math.max(count, Number(match[1]) + 1) : count;
  }, 0);
  const lines = Array.from({ length: lineCount }, (_, i) => {
    const description = text(`lines[${i}].description`);
    const poLine = order?.lines.find((l) => sameText(l.description, description));
    return {
      purchaseOrderItemId: poLine?.id ?? '',
      description,
      quantity: text(`lines[${i}].quantity`),
      unitPrice: text(`lines[${i}].unitPrice`),
    };
  });
  return {
    supplierId: supplier?.id ?? '',
    purchaseOrderId: order?.id ?? '',
    invoiceNumber: text('invoiceNumber'),
    invoiceDate: text('invoiceDate'),
    dueDate: text('dueDate'),
    currency: CURRENCIES.includes(currency as CurrencyCode)
      ? (currency as CurrencyCode)
      : ((supplier?.defaultCurrency as CurrencyCode | undefined) ?? 'EUR'),
    subtotalAmount: text('subtotalAmount'),
    taxAmount: text('taxAmount'),
    totalAmount: text('totalAmount'),
    notes: '',
    lines: lines.length > 0 ? lines : [{ ...EMPTY_INVOICE_LINE }],
  };
}

export const CONFIDENCE_LABELS: Record<ExtractedField['confidenceLevel'], string> = {
  HIGH: 'High confidence',
  MEDIUM: 'Medium confidence',
  LOW: 'Low confidence',
  UNKNOWN: 'Unknown',
};

/** The note under a form input: what was read and how sure the reader was. */
export function fieldNotes(extraction: Extraction): Record<string, string> {
  return Object.fromEntries(
    extraction.fields.map((f) => [
      formPath(f.path),
      f.value === null
        ? 'Not found in the document.'
        : `Read: ${f.value} · ${CONFIDENCE_LABELS[f.confidenceLevel]}`,
    ]),
  );
}
