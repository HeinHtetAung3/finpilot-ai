package com.finpilot.matching.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Everything the matching engine looks at, captured inside the matching transaction (under the PO and invoice row
 * locks). The engine never reads anything else, which is what makes a run repeatable and explainable.
 *
 * @param order                null when the invoice links to no PO (M1)
 * @param receivedByPoLine     cumulative received quantity per PO line id
 * @param billedElsewhereByPoLine quantity per PO line already billed on <em>other</em> submitted invoices
 *                             (pending approval, approved, payment-ready); drafts do not reserve quantity
 * @param duplicateReferences  references of other non-rejected invoices with the same supplier and normalised number
 * @param priceTolerancePercent tolerance of the current rule version (0 % in version 1, BD-5)
 */
public record MatchingInput(Invoice invoice, Order order, Map<UUID, BigDecimal> receivedByPoLine,
        Map<UUID, BigDecimal> billedElsewhereByPoLine, List<String> duplicateReferences,
        BigDecimal priceTolerancePercent) {

    public MatchingInput {
        Objects.requireNonNull(invoice);
        receivedByPoLine = Map.copyOf(receivedByPoLine);
        billedElsewhereByPoLine = Map.copyOf(billedElsewhereByPoLine);
        duplicateReferences = List.copyOf(duplicateReferences);
        Objects.requireNonNull(priceTolerancePercent);
    }

    public record Invoice(UUID supplierId, String currency, BigDecimal subtotalAmount, BigDecimal taxAmount,
            BigDecimal totalAmount, List<InvoiceLine> lines) {

        public Invoice {
            lines = List.copyOf(lines);
        }
    }

    /** {@code purchaseOrderItemId} may be null on a draft (M5). */
    public record InvoiceLine(int lineNumber, UUID invoiceItemId, UUID purchaseOrderItemId, BigDecimal quantity,
            BigDecimal unitPrice, BigDecimal lineAmount) {
    }

    /** @param billable true while goods can be billed against the order (issued, received or short-closed) */
    public record Order(UUID id, String poNumber, UUID supplierId, String currency, String status, boolean billable,
            List<OrderLine> lines) {

        public Order {
            lines = List.copyOf(lines);
        }
    }

    public record OrderLine(UUID id, int lineNumber, BigDecimal quantity, BigDecimal unitPrice) {
    }
}
