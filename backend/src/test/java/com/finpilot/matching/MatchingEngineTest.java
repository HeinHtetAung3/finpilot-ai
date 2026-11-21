package com.finpilot.matching;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.finpilot.common.money.Money;
import com.finpilot.matching.domain.DiscrepancyCode;
import com.finpilot.matching.domain.MatchingEngine;
import com.finpilot.matching.domain.MatchingInput;
import com.finpilot.matching.domain.MatchingInput.InvoiceLine;
import com.finpilot.matching.domain.MatchingInput.Order;
import com.finpilot.matching.domain.MatchingInput.OrderLine;
import com.finpilot.matching.domain.MatchingResult;
import com.finpilot.matching.domain.MatchingResult.Discrepancy;

/**
 * The matching engine as a pure function: one test per rule M1–M10 plus the interactions that make results
 * explainable (precedence, cumulative quantities, scale-insensitive comparisons, determinism).
 */
class MatchingEngineTest {

    private static final UUID SUPPLIER = UUID.randomUUID();
    private static final UUID PO_LINE_1 = UUID.randomUUID();
    private static final UUID PO_LINE_2 = UUID.randomUUID();
    private static final UUID PO = UUID.randomUUID();

    private Order order = new Order(PO, "PO-000002", SUPPLIER, "EUR", "PARTIALLY_RECEIVED", true, List.of(
            new OrderLine(PO_LINE_1, 1, new BigDecimal("10.000"), new BigDecimal("180.0000")),
            new OrderLine(PO_LINE_2, 2, new BigDecimal("5.000"), new BigDecimal("20.0000"))));
    private final Map<UUID, BigDecimal> received = new HashMap<>(Map.of(
            PO_LINE_1, new BigDecimal("10.000"), PO_LINE_2, new BigDecimal("5.000")));
    private final Map<UUID, BigDecimal> billedElsewhere = new HashMap<>();
    private final List<String> duplicates = new ArrayList<>();
    private BigDecimal tolerance = BigDecimal.ZERO;
    private UUID invoiceSupplier = SUPPLIER;
    private String invoiceCurrency = "EUR";

    private static InvoiceLine line(int n, UUID poLine, String qty, String price) {
        BigDecimal q = new BigDecimal(qty);
        BigDecimal p = new BigDecimal(price);
        return new InvoiceLine(n, UUID.randomUUID(), poLine, q, p, Money.lineAmount(q, p));
    }

    /** Header amounts that add up to the lines exactly (so only the rule under test fires). */
    private MatchingResult evaluate(InvoiceLine... lines) {
        BigDecimal subtotal = Money.sum(List.of(lines).stream().map(InvoiceLine::lineAmount).toList());
        return evaluate(subtotal, new BigDecimal("10.00"), subtotal.add(new BigDecimal("10.00")), lines);
    }

    private MatchingResult evaluate(BigDecimal subtotal, BigDecimal tax, BigDecimal total, InvoiceLine... lines) {
        return MatchingEngine.evaluate(new MatchingInput(
                new MatchingInput.Invoice(invoiceSupplier, invoiceCurrency, subtotal, tax, total, List.of(lines)),
                order, received, billedElsewhere, duplicates, tolerance));
    }

    private static List<DiscrepancyCode> codes(MatchingResult result) {
        return result.discrepancies().stream().map(Discrepancy::code).toList();
    }

    @Test
    void aCleanInvoiceMatches() {
        MatchingResult result = evaluate(line(1, PO_LINE_1, "10", "180"), line(2, PO_LINE_2, "5", "20.00"));

        assertThat(result.matched()).isTrue();
        assertThat(result.discrepancies()).isEmpty();
        assertThat(result.lines()).allMatch(MatchingResult.LineResult::matched);
        assertThat(result.lines().get(0).availableQuantity()).isEqualByComparingTo("10");
    }

    @Test
    void m1WithoutAPurchaseOrderOnlyHeaderRulesRun() {
        order = null;

        MatchingResult result = evaluate(line(1, null, "1", "1"));

        assertThat(codes(result)).containsExactly(DiscrepancyCode.PO_NOT_FOUND);
        assertThat(result.matched()).isFalse();
        assertThat(result.lines()).singleElement().satisfies(l -> assertThat(l.orderedQuantity()).isNull());
    }

    @Test
    void m2AnOrderThatIsNotBillableSkipsTheLineRules() {
        order = new Order(PO, "PO-000005", SUPPLIER, "EUR", "DRAFT", false, order.lines());

        MatchingResult result = evaluate(line(1, PO_LINE_1, "99", "1"));

        assertThat(codes(result)).containsExactly(DiscrepancyCode.PO_NOT_ISSUED);
        assertThat(result.discrepancies().get(0).message()).contains("PO-000005 is draft");
    }

    @Test
    void m3AndM4SupplierAndCurrencyAreHeaderFindings() {
        invoiceSupplier = UUID.randomUUID();
        invoiceCurrency = "USD";

        MatchingResult result = evaluate(line(1, PO_LINE_1, "1", "180"));

        assertThat(codes(result)).containsExactly(DiscrepancyCode.SUPPLIER_MISMATCH,
                DiscrepancyCode.CURRENCY_MISMATCH);
        assertThat(result.discrepancies()).allMatch(d -> d.invoiceLineNumber() == null);
        assertThat(result.discrepancies().get(1).expectedValue()).isEqualTo("EUR");
        assertThat(result.discrepancies().get(1).actualValue()).isEqualTo("USD");
    }

    @Test
    void m5LinesMustMapToALineOfThisOrder() {
        MatchingResult result = evaluate(line(1, null, "1", "180"), line(2, UUID.randomUUID(), "1", "20"));

        assertThat(codes(result)).containsExactly(DiscrepancyCode.LINE_NOT_FOUND, DiscrepancyCode.LINE_NOT_FOUND);
        assertThat(result.discrepancies().get(0).actualValue()).isEqualTo("not linked");
        assertThat(result.discrepancies().get(1).actualValue()).isEqualTo("a line of another order");
        assertThat(result.discrepancies()).extracting(Discrepancy::invoiceLineNumber).containsExactly(1, 2);
    }

    @Test
    void m6NothingReceivedTakesPrecedenceOverTheQuantityRule() {
        received.put(PO_LINE_1, BigDecimal.ZERO);

        MatchingResult result = evaluate(line(1, PO_LINE_1, "10", "180"));

        assertThat(codes(result)).containsExactly(DiscrepancyCode.MISSING_GOODS_RECEIPT);
    }

    @Test
    void m7TheScenarioOfPo2BillsTenWithOnlySixReceived() {
        received.put(PO_LINE_1, new BigDecimal("6.000"));

        MatchingResult result = evaluate(line(1, PO_LINE_1, "10", "180"));

        assertThat(codes(result)).containsExactly(DiscrepancyCode.QUANTITY_EXCEEDS_RECEIPTS);
        Discrepancy d = result.discrepancies().get(0);
        assertThat(d.expectedValue()).isEqualTo("6.000");
        assertThat(d.actualValue()).isEqualTo("10.000");
        assertThat(d.message()).isEqualTo("Invoiced 10.000 but only 6.000 received and not yet billed.");
        assertThat(d.purchaseOrderLineNumber()).isEqualTo(1);
    }

    @Test
    void m7QuantityBilledOnOtherSubmittedInvoicesIsNotAvailableAgain() {
        billedElsewhere.put(PO_LINE_1, new BigDecimal("7.000"));

        MatchingResult result = evaluate(line(1, PO_LINE_1, "4", "180"));

        assertThat(codes(result)).containsExactly(DiscrepancyCode.QUANTITY_EXCEEDS_RECEIPTS);
        assertThat(result.discrepancies().get(0).message())
                .contains("only 3.000 received and not yet billed (10.000 received, 7.000 billed on other invoices)");
        assertThat(result.lines().get(0).availableQuantity()).isEqualByComparingTo("3");
        assertThat(evaluate(line(1, PO_LINE_1, "3", "180")).matched()).as("exactly the rest").isTrue();
    }

    @Test
    void m7SeveralLinesBillingTheSamePoLineCountTogether() {
        MatchingResult result = evaluate(line(1, PO_LINE_1, "6", "180"), line(2, PO_LINE_1, "5", "180"));

        assertThat(codes(result)).containsExactly(DiscrepancyCode.QUANTITY_EXCEEDS_RECEIPTS);
        assertThat(result.discrepancies().get(0).invoiceLineNumber()).isEqualTo(2);
        assertThat(result.discrepancies().get(0).actualValue()).isEqualTo("11.000");
    }

    @Test
    void m8TheScenarioOfPo3PriceDiffersWithZeroTolerance() {
        MatchingResult result = evaluate(line(1, PO_LINE_2, "5", "21"));

        assertThat(codes(result)).containsExactly(DiscrepancyCode.UNIT_PRICE_MISMATCH);
        Discrepancy d = result.discrepancies().get(0);
        assertThat(d.expectedValue()).isEqualTo("20.0000");
        assertThat(d.actualValue()).isEqualTo("21.0000");
        assertThat(d.tolerancePercent()).isEqualByComparingTo("0");
        assertThat(d.message()).endsWith("(no tolerance).");
        assertThat(evaluate(line(1, PO_LINE_2, "5", "20.0000")).matched()).as("scale is irrelevant").isTrue();
    }

    @Test
    void m8ToleranceComesFromTheRuleVersion() {
        tolerance = new BigDecimal("5.00");

        assertThat(evaluate(line(1, PO_LINE_2, "5", "21.00")).matched()).as("exactly 5 %").isTrue();
        assertThat(codes(evaluate(line(1, PO_LINE_2, "5", "21.0001"))))
                .containsExactly(DiscrepancyCode.UNIT_PRICE_MISMATCH);
    }

    @Test
    void m9StatedTotalsMustAddUpButAreOneFinding() {
        InvoiceLine line = line(1, PO_LINE_1, "10", "180"); // 1800.00

        assertThat(codes(evaluate(new BigDecimal("1800.00"), new BigDecimal("342.00"), new BigDecimal("2142.00"),
                line))).isEmpty();
        MatchingResult subtotal = evaluate(new BigDecimal("1700.00"), new BigDecimal("342.00"),
                new BigDecimal("2142.00"), line);
        assertThat(codes(subtotal)).containsExactly(DiscrepancyCode.TOTAL_MISMATCH);
        assertThat(subtotal.discrepancies().get(0).message()).contains("lines add up to 1800.00")
                .contains("also differs from the stated total");
        MatchingResult total = evaluate(new BigDecimal("1800.00"), new BigDecimal("342.00"),
                new BigDecimal("2143.00"), line);
        assertThat(total.discrepancies()).singleElement().satisfies(d -> {
            assertThat(d.expectedValue()).isEqualTo("2142.00");
            assertThat(d.actualValue()).isEqualTo("2143.00");
        });
    }

    @Test
    void m10ADuplicateNumberIsAHeaderFinding() {
        duplicates.add("AP-000001");

        MatchingResult result = evaluate(line(1, PO_LINE_1, "1", "180"));

        assertThat(codes(result)).containsExactly(DiscrepancyCode.DUPLICATE_INVOICE);
        assertThat(result.discrepancies().get(0).message()).contains("AP-000001");
    }

    @Test
    void findingsAreReportedInRuleOrderAndTheEngineIsDeterministic() {
        invoiceCurrency = "GBP";
        received.put(PO_LINE_1, new BigDecimal("6"));
        duplicates.add("AP-000009");
        InvoiceLine one = line(1, PO_LINE_1, "10", "181");

        MatchingResult first = evaluate(new BigDecimal("1.00"), BigDecimal.ZERO, new BigDecimal("1.00"), one);
        MatchingResult second = evaluate(new BigDecimal("1.00"), BigDecimal.ZERO, new BigDecimal("1.00"), one);

        assertThat(codes(first)).containsExactly(DiscrepancyCode.CURRENCY_MISMATCH,
                DiscrepancyCode.QUANTITY_EXCEEDS_RECEIPTS, DiscrepancyCode.UNIT_PRICE_MISMATCH,
                DiscrepancyCode.TOTAL_MISMATCH, DiscrepancyCode.DUPLICATE_INVOICE);
        assertThat(second).isEqualTo(first);
    }

    @Test
    void longValuesAreCutToTheirColumns() {
        for (int i = 0; i < 40; i++) {
            duplicates.add("AP-" + String.format("%06d", i));
        }

        Discrepancy d = evaluate(line(1, PO_LINE_1, "1", "180")).discrepancies().get(0);

        assertThat(d.actualValue()).hasSize(100).endsWith("…");
        assertThat(d.message().length()).isLessThanOrEqualTo(300);
    }
}
