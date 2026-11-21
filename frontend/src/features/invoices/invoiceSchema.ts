import { z } from 'zod';

import { isDecimal } from '../../lib/decimal';
import { CURRENCIES } from '../../types/api';
import type { InvoiceRequest } from '../../types/invoice';

/**
 * Client rules mirroring `InvoiceRequests` (backend): shape only. Whether supplier, PO, currency, lines and the
 * stated totals agree is shown as a warning on the form and decided by matching, exactly like the server.
 */
const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

const amount = z
  .string()
  .trim()
  .refine((v) => isDecimal(v, 2), 'Enter an amount with up to 2 decimals, e.g. 1250.00.');

const lineSchema = z.object({
  purchaseOrderItemId: z.string(),
  description: z
    .string()
    .trim()
    .min(1, 'Describe the item.')
    .max(300, 'Use at most 300 characters.'),
  quantity: z
    .string()
    .trim()
    .refine((v) => isDecimal(v, 3), 'Enter a number with up to 3 decimals, e.g. 10 or 2.5.')
    .refine((v) => !isDecimal(v, 3) || Number(v) > 0, 'Quantity must be greater than 0.')
    .refine((v) => !isDecimal(v, 3) || Number(v) <= 1_000_000, 'Use at most 1,000,000.'),
  unitPrice: z
    .string()
    .trim()
    .refine((v) => isDecimal(v, 4), 'Enter a price with up to 4 decimals, e.g. 12.50.')
    .refine((v) => !isDecimal(v, 4) || Number(v) <= 10_000_000, 'Use at most 10,000,000.'),
});

export const invoiceSchema = z
  .object({
    supplierId: z.string().min(1, 'Choose a supplier.'),
    purchaseOrderId: z.string(),
    invoiceNumber: z
      .string()
      .trim()
      .min(1, 'Enter the number printed on the invoice.')
      .max(50, 'Use at most 50 characters.')
      .regex(/[A-Za-z0-9]/, 'The number needs at least one letter or digit.'),
    invoiceDate: z.string().regex(ISO_DATE, 'Enter the invoice date.'),
    dueDate: z.string().refine((v) => v === '' || ISO_DATE.test(v), 'Enter a valid date.'),
    currency: z.enum(CURRENCIES, 'Choose a currency.'),
    subtotalAmount: amount,
    taxAmount: amount,
    totalAmount: amount,
    notes: z.string().trim().max(1000, 'Use at most 1000 characters.'),
    lines: z
      .array(lineSchema)
      .min(1, 'Add at least one line.')
      .max(50, 'An invoice can have at most 50 lines.'),
  })
  .refine((i) => i.dueDate === '' || i.dueDate >= i.invoiceDate, {
    path: ['dueDate'],
    message: 'The due date cannot be before the invoice date.',
  });

export type InvoiceFormValues = z.infer<typeof invoiceSchema>;
export type InvoiceLineValues = InvoiceFormValues['lines'][number];

export const EMPTY_INVOICE_LINE: InvoiceLineValues = {
  purchaseOrderItemId: '',
  description: '',
  quantity: '',
  unitPrice: '',
};

/** Form values → API request: empty optional values become `null`. */
export function toInvoiceRequest(values: InvoiceFormValues): InvoiceRequest {
  return {
    supplierId: values.supplierId,
    purchaseOrderId: values.purchaseOrderId === '' ? null : values.purchaseOrderId,
    invoiceNumber: values.invoiceNumber,
    invoiceDate: values.invoiceDate,
    dueDate: values.dueDate === '' ? null : values.dueDate,
    currency: values.currency,
    subtotalAmount: values.subtotalAmount,
    taxAmount: values.taxAmount,
    totalAmount: values.totalAmount,
    notes: values.notes === '' ? null : values.notes,
    lines: values.lines.map((line) => ({
      purchaseOrderItemId: line.purchaseOrderItemId === '' ? null : line.purchaseOrderItemId,
      description: line.description,
      quantity: line.quantity,
      unitPrice: line.unitPrice,
    })),
  };
}

/** Server field paths → form paths (`lines[0].quantity` → `lines.0.quantity`; class-level date rule → dueDate). */
export function toInvoiceFormPath(serverField: string): string {
  if (serverField === 'dueAfterInvoiceDate') return 'dueDate';
  return serverField.replace(/\[(\d+)\]/g, '.$1');
}
