package com.finpilot.invoice.seed;

import java.util.Map;
import java.util.UUID;

/** Output of {@link InvoiceSeeder}: invoice ids by reference, for later seeders (matching, approvals). */
public record SeededInvoices(Map<String, UUID> idsByReference) {

    public SeededInvoices {
        idsByReference = Map.copyOf(idsByReference);
    }

    public UUID id(String reference) {
        UUID id = idsByReference.get(reference);
        if (id == null) {
            throw new IllegalStateException("Invoice " + reference + " was not seeded");
        }
        return id;
    }
}
