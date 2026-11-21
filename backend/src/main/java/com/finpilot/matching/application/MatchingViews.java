package com.finpilot.matching.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read models of matching runs; entities never leave the service layer. */
public final class MatchingViews {

    private MatchingViews() {
    }

    /** "Checked by"; null actor = SYSTEM (seed data). */
    public record Actor(String displayName, String title) {
    }

    public record Summary(UUID id, UUID invoiceId, int runNumber, int ruleVersion, String trigger, String outcome,
            int discrepancyCount, Instant checkedAt, Actor checkedBy) {
    }

    public record Line(int invoiceLineNumber, Integer purchaseOrderLineNumber, BigDecimal invoicedQuantity,
            BigDecimal invoiceUnitPrice, BigDecimal orderedQuantity, BigDecimal poUnitPrice,
            BigDecimal receivedQuantity, BigDecimal previouslyBilledQuantity, BigDecimal availableQuantity,
            String outcome) {
    }

    public record Discrepancy(String code, String severity, Integer invoiceLineNumber,
            Integer purchaseOrderLineNumber, String expectedValue, String actualValue, BigDecimal tolerancePercent,
            String message) {
    }

    public record Detail(UUID id, UUID invoiceId, String invoiceReference, int runNumber, int ruleVersion,
            BigDecimal priceTolerancePercent, int invoiceRevision, long invoiceVersion, String trigger,
            String outcome, Instant checkedAt, Actor checkedBy, List<Line> lines, List<Discrepancy> discrepancies,
            Integer exceptionsOpened, Integer exceptionsResolved) {

        /** Only the response to a run reports its effect on exceptions; a stored run is read without it. */
        Detail withExceptions(int opened, int resolved) {
            return new Detail(id, invoiceId, invoiceReference, runNumber, ruleVersion, priceTolerancePercent,
                    invoiceRevision, invoiceVersion, trigger, outcome, checkedAt, checkedBy, lines, discrepancies,
                    opened, resolved);
        }
    }
}
