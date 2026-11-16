package com.finpilot.invoice.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.finpilot.common.money.CurrencyCode;

/**
 * Everything a clerk enters for a draft invoice (header as printed + complete line list), validated for shape at the
 * API boundary and normalised here. Whether supplier, PO, currency, lines and totals agree is not checked here: that
 * is matching's job (Phase 7), so a draft can hold exactly what the supplier sent.
 */
public record InvoiceDraft(UUID supplierId, UUID purchaseOrderId, String invoiceNumber, LocalDate invoiceDate,
        LocalDate dueDate, CurrencyCode currency, BigDecimal subtotalAmount, BigDecimal taxAmount,
        BigDecimal totalAmount, String notes, List<Line> lines) {

    public InvoiceDraft {
        Objects.requireNonNull(supplierId, "supplierId");
        invoiceNumber = Objects.requireNonNull(invoiceNumber, "invoiceNumber").strip();
        InvoiceNumbers.normalize(invoiceNumber); // fails fast for numbers without letters or digits
        Objects.requireNonNull(invoiceDate, "invoiceDate");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(subtotalAmount, "subtotalAmount");
        Objects.requireNonNull(taxAmount, "taxAmount");
        Objects.requireNonNull(totalAmount, "totalAmount");
        notes = notes == null || notes.isBlank() ? null : notes.strip();
        lines = List.copyOf(lines);
        if (lines.isEmpty()) {
            throw new IllegalArgumentException("An invoice needs at least one line");
        }
    }

    public String normalizedNumber() {
        return InvoiceNumbers.normalize(invoiceNumber);
    }

    /** One billed line; {@code purchaseOrderItemId} may be null on a draft (matching reports LINE_NOT_FOUND). */
    public record Line(UUID purchaseOrderItemId, String description, BigDecimal quantity, BigDecimal unitPrice) {

        public Line {
            description = Objects.requireNonNull(description, "description").strip();
            Objects.requireNonNull(quantity, "quantity");
            Objects.requireNonNull(unitPrice, "unitPrice");
        }
    }
}
