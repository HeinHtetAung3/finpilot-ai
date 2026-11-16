import { z } from 'zod';

import { isDecimal } from '../../lib/decimal';
import { CURRENCIES } from '../../types/api';
import type { PurchaseOrderRequest } from '../../types/purchaseOrder';

/**
 * Client rules mirroring `PurchaseOrderRequests` (backend) for instant feedback. The server re-validates everything
 * and computes line numbers and amounts; its field errors are shown on the same fields.
 */
const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

const lineSchema = z.object({
  itemCode: z.string().trim().max(40, 'Use at most 40 characters.'),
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
  unitOfMeasure: z
    .string()
    .trim()
    .min(1, 'Enter a unit, e.g. EA.')
    .max(10, 'Use at most 10 characters.'),
  unitPrice: z
    .string()
    .trim()
    .refine((v) => isDecimal(v, 4), 'Enter a price with up to 4 decimals, e.g. 12.50.')
    .refine((v) => !isDecimal(v, 4) || Number(v) <= 10_000_000, 'Use at most 10,000,000.'),
});

export const purchaseOrderSchema = z
  .object({
    supplierId: z.string().min(1, 'Choose a supplier.'),
    currency: z.enum(CURRENCIES, 'Choose a currency.'),
    orderDate: z.string().regex(ISO_DATE, 'Enter the order date.'),
    expectedDeliveryDate: z
      .string()
      .refine((v) => v === '' || ISO_DATE.test(v), 'Enter a valid date.'),
    notes: z.string().trim().max(1000, 'Use at most 1000 characters.'),
    lines: z
      .array(lineSchema)
      .min(1, 'Add at least one line.')
      .max(50, 'A purchase order can have at most 50 lines.'),
  })
  .refine((po) => po.expectedDeliveryDate === '' || po.expectedDeliveryDate >= po.orderDate, {
    path: ['expectedDeliveryDate'],
    message: 'Expected delivery cannot be before the order date.',
  });

export type PurchaseOrderFormValues = z.infer<typeof purchaseOrderSchema>;
export type PurchaseOrderLineValues = PurchaseOrderFormValues['lines'][number];

export const EMPTY_LINE: PurchaseOrderLineValues = {
  itemCode: '',
  description: '',
  quantity: '',
  unitOfMeasure: 'EA',
  unitPrice: '',
};

/** Form values → API request: empty optional text becomes `null`; units are sent uppercase. */
export function toPurchaseOrderRequest(values: PurchaseOrderFormValues): PurchaseOrderRequest {
  return {
    supplierId: values.supplierId,
    currency: values.currency,
    orderDate: values.orderDate,
    expectedDeliveryDate: values.expectedDeliveryDate === '' ? null : values.expectedDeliveryDate,
    notes: values.notes === '' ? null : values.notes,
    lines: values.lines.map((line) => ({
      itemCode: line.itemCode === '' ? null : line.itemCode,
      description: line.description,
      quantity: line.quantity,
      unitOfMeasure: line.unitOfMeasure.toUpperCase(),
      unitPrice: line.unitPrice,
    })),
  };
}

/**
 * Server field paths → form paths: `lines[0].quantity` → `lines.0.quantity`; the class-level date rule
 * (`deliveryAfterOrder`) belongs to the delivery date field.
 */
export function toFormPath(serverField: string): string {
  if (serverField === 'deliveryAfterOrder') return 'expectedDeliveryDate';
  return serverField.replace(/\[(\d+)\]/g, '.$1');
}
