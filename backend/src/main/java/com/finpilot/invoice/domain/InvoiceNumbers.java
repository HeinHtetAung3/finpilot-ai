package com.finpilot.invoice.domain;

import java.util.Locale;

/**
 * Supplier invoice number normalisation for duplicate detection (BD-13): uppercase, then keep only {@code A–Z} and
 * {@code 0–9}. Leading zeros are kept, so {@code inv-001 / 2026} and {@code INV0012026} are the same number, while
 * {@code 001} and {@code 1} are not.
 */
public final class InvoiceNumbers {

    private InvoiceNumbers() {
    }

    public static String normalize(String supplierInvoiceNumber) {
        String normalized = supplierInvoiceNumber.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("An invoice number needs at least one letter or digit");
        }
        return normalized;
    }
}
