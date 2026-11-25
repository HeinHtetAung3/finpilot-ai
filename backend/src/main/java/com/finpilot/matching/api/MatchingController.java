package com.finpilot.matching.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.finpilot.common.money.Money;
import com.finpilot.common.web.PageRequests;
import com.finpilot.common.web.PageResponse;
import com.finpilot.matching.application.MatchingService;
import com.finpilot.matching.application.MatchingViews;
import com.finpilot.security.DemoPrincipal;

/**
 * Matching endpoints (docs/api-design.md §3.7). Running needs AP_CLERK (enforced in the service); reading the history
 * is open to every identity of the workspace. Quantities and prices are fixed-scale strings, never floats.
 */
@RestController
@RequestMapping("/api/v1")
public class MatchingController {

    private final MatchingService matching;

    public MatchingController(MatchingService matching) {
        this.matching = matching;
    }

    @PostMapping("/invoices/{id}/match")
    public MatchingResultResponse run(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return MatchingResultResponse.from(matching.run(principal, id));
    }

    @GetMapping("/invoices/{id}/matching-results")
    public PageResponse<MatchingRunSummaryResponse> history(@AuthenticationPrincipal DemoPrincipal principal,
            @PathVariable UUID id, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        Pageable pageable = PageRequests.of(page, size, null, Map.of(), Sort.by(Sort.Order.desc("runNumber")), "id");
        return PageResponse.from(matching.history(principal, id, pageable), MatchingRunSummaryResponse::from);
    }

    @GetMapping("/matching-results/{id}")
    public MatchingResultResponse get(@AuthenticationPrincipal DemoPrincipal principal, @PathVariable UUID id) {
        return MatchingResultResponse.from(matching.get(principal, id));
    }

    public record ActorResponse(String displayName, String title) {

        static ActorResponse of(MatchingViews.Actor a) {
            return a == null ? null : new ActorResponse(a.displayName(), a.title());
        }
    }

    public record MatchingRunSummaryResponse(UUID id, int runNumber, int rulesVersion, String trigger, String outcome,
            int discrepancyCount, Instant checkedAt, ActorResponse checkedBy) {

        static MatchingRunSummaryResponse from(MatchingViews.Summary s) {
            return new MatchingRunSummaryResponse(s.id(), s.runNumber(), s.ruleVersion(), s.trigger(), s.outcome(),
                    s.discrepancyCount(), s.checkedAt(), ActorResponse.of(s.checkedBy()));
        }
    }

    /** One line of the three-way comparison: invoice vs PO vs receipts (null sides = no PO line). */
    public record LineResponse(int invoiceLine, Integer poLine, String invoicedQuantity, String invoiceUnitPrice,
            String orderedQuantity, String poUnitPrice, String receivedQuantity, String previouslyBilledQuantity,
            String availableQuantity, String outcome) {

        static LineResponse from(MatchingViews.Line l) {
            return new LineResponse(l.invoiceLineNumber(), l.purchaseOrderLineNumber(),
                    Money.formatQuantity(l.invoicedQuantity()), Money.formatUnitPrice(l.invoiceUnitPrice()),
                    qty(l.orderedQuantity()), price(l.poUnitPrice()), qty(l.receivedQuantity()),
                    qty(l.previouslyBilledQuantity()), qty(l.availableQuantity()), l.outcome());
        }
    }

    public record DiscrepancyResponse(String code, String severity, Integer invoiceLine, Integer poLine,
            String expected, String actual, String tolerancePercent, String message) {

        static DiscrepancyResponse from(MatchingViews.Discrepancy d) {
            return new DiscrepancyResponse(d.code(), d.severity(), d.invoiceLineNumber(), d.purchaseOrderLineNumber(),
                    d.expectedValue(), d.actualValue(),
                    d.tolerancePercent() == null ? null : d.tolerancePercent().toPlainString(), d.message());
        }
    }

    public record MatchingResultResponse(UUID id, UUID invoiceId, String invoiceReference, int runNumber,
            int rulesVersion, String priceTolerancePercent, int invoiceRevision, long invoiceVersion, String trigger,
            String outcome, Instant checkedAt, ActorResponse checkedBy, List<LineResponse> lines,
            List<DiscrepancyResponse> discrepancies, Integer exceptionsOpened, Integer exceptionsResolved) {

        public static MatchingResultResponse from(MatchingViews.Detail d) {
            return new MatchingResultResponse(d.id(), d.invoiceId(), d.invoiceReference(), d.runNumber(),
                    d.ruleVersion(), d.priceTolerancePercent().toPlainString(), d.invoiceRevision(),
                    d.invoiceVersion(), d.trigger(), d.outcome(), d.checkedAt(), ActorResponse.of(d.checkedBy()),
                    d.lines().stream().map(LineResponse::from).toList(),
                    d.discrepancies().stream().map(DiscrepancyResponse::from).toList(), d.exceptionsOpened(),
                    d.exceptionsResolved());
        }
    }

    private static String qty(java.math.BigDecimal value) {
        return value == null ? null : Money.formatQuantity(value);
    }

    private static String price(java.math.BigDecimal value) {
        return value == null ? null : Money.formatUnitPrice(value);
    }
}
