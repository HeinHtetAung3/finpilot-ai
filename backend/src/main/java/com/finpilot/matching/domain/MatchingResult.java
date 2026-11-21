package com.finpilot.matching.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** What one evaluation found: a per-line comparison snapshot and the discrepancies (empty = MATCHED). */
public record MatchingResult(List<LineResult> lines, List<Discrepancy> discrepancies) {

    public MatchingResult {
        lines = List.copyOf(lines);
        discrepancies = List.copyOf(discrepancies);
    }

    public boolean matched() {
        return discrepancies.stream().noneMatch(d -> d.severity() == Severity.BLOCKING);
    }

    public enum Severity {
        BLOCKING,
        WARNING
    }

    /** One finding. {@code invoiceLineNumber == null} means a header-level finding. */
    public record Discrepancy(DiscrepancyCode code, Severity severity, Integer invoiceLineNumber,
            Integer purchaseOrderLineNumber, String expectedValue, String actualValue, BigDecimal tolerancePercent,
            String message) {
    }

    /** The values compared for one invoice line (PO and receipt sides are null when there is no PO line). */
    public record LineResult(int invoiceLineNumber, UUID invoiceItemId, UUID purchaseOrderItemId,
            Integer purchaseOrderLineNumber, BigDecimal invoicedQuantity, BigDecimal invoiceUnitPrice,
            BigDecimal orderedQuantity, BigDecimal poUnitPrice, BigDecimal receivedQuantity,
            BigDecimal previouslyBilledQuantity, BigDecimal availableQuantity, boolean matched) {
    }
}
