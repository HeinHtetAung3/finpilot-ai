package com.finpilot.supplier.domain;

import java.util.Objects;

import com.finpilot.common.money.CurrencyCode;

/**
 * The editable attributes of a supplier, already validated at the API boundary. Text is normalised here (trimmed;
 * blank optional values become {@code null}) so every write path stores the same canonical form.
 */
public record SupplierDetails(String name, String contactName, String contactEmail, CurrencyCode defaultCurrency,
        int paymentTermsDays) {

    public SupplierDetails {
        name = Objects.requireNonNull(name, "name").strip();
        contactName = blankToNull(contactName);
        contactEmail = blankToNull(contactEmail);
        Objects.requireNonNull(defaultCurrency, "defaultCurrency");
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
