import { z } from 'zod';

import { CURRENCIES } from '../../types/api';
import type { SupplierFields } from '../../types/supplier';

/**
 * Client-side rules mirroring the backend (docs/api-design.md §3.3) for instant feedback. The server remains the
 * authority: it re-validates everything and its field errors are shown on the same fields.
 */
const RESERVED_EMAIL =
  /^[A-Za-z0-9._%+-]+@((?:[A-Za-z0-9-]+\.)*example\.(?:com|org|net)|(?:[A-Za-z0-9-]+\.)+test)$/i;

const detailsShape = {
  name: z
    .string()
    .trim()
    .min(2, 'Enter at least 2 characters.')
    .max(200, 'Use at most 200 characters.'),
  contactName: z.string().trim().max(120, 'Use at most 120 characters.'),
  contactEmail: z
    .string()
    .trim()
    .max(254, 'Use at most 254 characters.')
    .refine(
      (value) => value === '' || RESERVED_EMAIL.test(value),
      'Use a reserved example address, e.g. ap@supplier.example.com (demo data only).',
    ),
  defaultCurrency: z.enum(CURRENCIES, 'Choose a currency.'),
  paymentTermsDays: z
    .number('Enter a whole number of days.')
    .int('Enter a whole number of days.')
    .min(0, 'Use 0 to 180 days.')
    .max(180, 'Use 0 to 180 days.'),
};

export const supplierCreateSchema = z.object({
  supplierCode: z
    .string()
    .trim()
    .regex(/^[A-Z0-9-]{3,20}$/, 'Use 3–20 characters: uppercase letters, digits or "-".'),
  ...detailsShape,
});

export const supplierEditSchema = z.object(detailsShape);

export type SupplierCreateValues = z.infer<typeof supplierCreateSchema>;
export type SupplierEditValues = z.infer<typeof supplierEditSchema>;

/** Form values → API fields: empty optional text becomes `null`. */
export function toSupplierFields(values: SupplierEditValues): SupplierFields {
  return {
    name: values.name,
    contactName: values.contactName === '' ? null : values.contactName,
    contactEmail: values.contactEmail === '' ? null : values.contactEmail,
    defaultCurrency: values.defaultCurrency,
    paymentTermsDays: values.paymentTermsDays,
  };
}
