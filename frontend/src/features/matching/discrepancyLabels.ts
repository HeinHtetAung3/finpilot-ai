import type { DiscrepancyCode } from '../../types/matching';

/** Plain-language names and next steps per rule (ui-design §6 exception messages). */
export const DISCREPANCY_INFO: Record<
  DiscrepancyCode,
  { title: string; rule: string; fix: string }
> = {
  PO_NOT_FOUND: {
    title: 'No purchase order',
    rule: 'M1',
    fix: 'Link the invoice to the purchase order it bills, then run matching again.',
  },
  PO_NOT_ISSUED: {
    title: 'Purchase order not open for billing',
    rule: 'M2',
    fix: 'Choose an issued or received purchase order, or issue the order first.',
  },
  SUPPLIER_MISMATCH: {
    title: 'Different supplier',
    rule: 'M3',
    fix: 'Check whether the invoice belongs to another order or supplier.',
  },
  CURRENCY_MISMATCH: {
    title: 'Different currency',
    rule: 'M4',
    fix: 'Correct the invoice currency if it was entered wrongly; otherwise contact the supplier.',
  },
  LINE_NOT_FOUND: {
    title: 'Line not on this order',
    rule: 'M5',
    fix: 'Link the invoice line to a line of the invoice’s purchase order.',
  },
  MISSING_GOODS_RECEIPT: {
    title: 'Nothing received yet',
    rule: 'M6',
    fix: 'Record the goods receipt when the delivery arrives, then run matching again.',
  },
  QUANTITY_EXCEEDS_RECEIPTS: {
    title: 'Billed more than received',
    rule: 'M7',
    fix: 'Record the remaining receipt on the purchase order, or correct the invoiced quantity, then run matching again.',
  },
  UNIT_PRICE_MISMATCH: {
    title: 'Price differs from the order',
    rule: 'M8',
    fix: 'Correct the price if it was entered wrongly; otherwise ask the supplier for a corrected invoice.',
  },
  TOTAL_MISMATCH: {
    title: 'Totals do not add up',
    rule: 'M9',
    fix: 'Check the subtotal, tax and total as printed; ask the supplier if their arithmetic is wrong.',
  },
  DUPLICATE_INVOICE: {
    title: 'Possible duplicate',
    rule: 'M10',
    fix: 'Compare with the other invoice; discard this draft if it is a duplicate.',
  },
};
