package com.finpilot.matching.domain;

/**
 * Matching reason codes (business-workflows §4, rules M1–M10). Must match {@code ck_matching_discrepancies_code}
 * (Flyway V9). Every MVP code is blocking.
 */
public enum DiscrepancyCode {
    /** M1: the invoice links to no purchase order. */
    PO_NOT_FOUND,
    /** M2: the purchase order is not open for billing (draft or cancelled). */
    PO_NOT_ISSUED,
    /** M3: invoice supplier ≠ PO supplier. */
    SUPPLIER_MISMATCH,
    /** M4: invoice currency ≠ PO currency. */
    CURRENCY_MISMATCH,
    /** M5: an invoice line maps to no line of this PO. */
    LINE_NOT_FOUND,
    /** M6: nothing has been received on the PO line. */
    MISSING_GOODS_RECEIPT,
    /** M7: billed quantity exceeds the received, not yet billed quantity. */
    QUANTITY_EXCEEDS_RECEIPTS,
    /** M8: invoice unit price ≠ PO unit price (beyond the rule version's tolerance). */
    UNIT_PRICE_MISMATCH,
    /** M9: Σ lines ≠ subtotal, or subtotal + tax ≠ total. */
    TOTAL_MISMATCH,
    /** M10: another non-rejected invoice has the same supplier and normalised number. */
    DUPLICATE_INVOICE
}
