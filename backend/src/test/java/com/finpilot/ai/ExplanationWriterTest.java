package com.finpilot.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.finpilot.ai.domain.Explanation;
import com.finpilot.ai.domain.ExplanationWriter;
import com.finpilot.matching.application.MatchingViews;
import com.finpilot.matching.domain.DiscrepancyCode;

/** The fixed wording: sentences and arithmetic on the values a run stored. */
class ExplanationWriterTest {

    @Test
    void aMatchedRunHasNothingToExplain() {
        Explanation e = ExplanationWriter.explain(run(List.of(), List.of()));

        assertThat(e.summary()).isEqualTo(
                "Matching run 2 of AP-000007 found no issues: the invoice, the purchase order and the receipts agreed.");
        assertThat(e.items()).isEmpty();
    }

    @Test
    void quantityAboveReceiptsNamesTheExcessAndBothWaysOut() {
        Explanation.Item item = only(line("10", "180", "10", "180", "6", "0"), "QUANTITY_EXCEEDS_RECEIPTS", "6.000",
                "10.000");

        assertThat(item.cause()).isEqualTo("Invoice line 1 brings the quantity billed on purchase order line 1 to 10, "
                + "but only 6 can be billed, so 4 are too many.");
        assertThat(item.nextStep()).startsWith("If the missing 4 were delivered, record the receipt; otherwise correct");
    }

    @Test
    void quantityAlreadyBilledIsNamed() {
        Explanation.Item item = only(line("3", "10", "10", "10", "6", "4.5"), "QUANTITY_EXCEEDS_RECEIPTS", "1.500",
                "3.000");

        assertThat(item.cause()).endsWith("so 1.5 are too many. 6 were received and 4.5 are already billed on other "
                + "invoices.");
    }

    @Test
    void aFullyBilledDeliveryPointsAtADuplicate() {
        Explanation.Item item = only(line("6", "10", "10", "10", "6", "6"), "QUANTITY_EXCEEDS_RECEIPTS", "0.000",
                "6.000");

        assertThat(item.nextStep()).startsWith("Check whether this delivery was already billed");
    }

    @Test
    void moreThanOrderedCannotBeFixedByAReceipt() {
        Explanation.Item item = only(line("12", "10", "10", "10", "10", "0"), "QUANTITY_EXCEEDS_RECEIPTS", "10.000",
                "12.000");

        assertThat(item.nextStep()).startsWith("Only 10 were ordered, so a further receipt cannot cover it.");
    }

    @Test
    void whatOtherInvoicesBilledCountsTowardsTheOrderedQuantity() {
        // 10 ordered and received, 4 billed elsewhere: 6 left, this invoice bills 8 (12 of 10 in all).
        Explanation.Item item = only(line("8", "10", "10", "10", "10", "4"), "QUANTITY_EXCEEDS_RECEIPTS", "6.000",
                "8.000");

        assertThat(item.nextStep()).startsWith("Only 10 were ordered, so a further receipt cannot cover it.");
    }

    @Test
    void aHigherPriceShowsDifferencePercentAndEffect() {
        Explanation.Item item = only(line("5", "105", "5", "100", "5", "0"), "UNIT_PRICE_MISMATCH", "100.0000",
                "105.0000");

        assertThat(item.cause()).isEqualTo("Invoice line 1 charges 105.00 per unit, but the order says 100.00. "
                + "That is 5.00 (5%) more per unit and 25.00 more for 5.");
    }

    @Test
    void aTinyPriceDifferenceIsNotRoundedAway() {
        Explanation.Item item = only(line("3", "0.3333", "3", "0.3335", "3", "0"), "UNIT_PRICE_MISMATCH", "0.3335",
                "0.3333");

        // 3 x 0.3335 = 1.0005 -> 1.00 and 3 x 0.3333 = 0.9999 -> 1.00: no effect on the rounded line amount
        assertThat(item.cause()).isEqualTo("Invoice line 1 charges 0.3333 per unit, but the order says 0.3335. "
                + "That is 0.0002 (0.06%) less per unit and 0.00 less for 3.");
    }

    @Test
    void aFreeOrderLineHasNoPercentage() {
        assertThat(only(line("1", "5", "1", "0", "1", "0"), "UNIT_PRICE_MISMATCH", "0.0000", "5.0000").cause())
                .contains("the order says 0.00. That is 5.00 more per unit");
    }

    @Test
    void aTotalMismatchShowsTheDifference() {
        Explanation.Item item = ExplanationWriter.explain(run(List.of(), List.of(discrepancy("TOTAL_MISMATCH", null,
                "540.00", "545.00")))).items().getFirst();

        assertThat(item.cause()).isEqualTo("Stored message. The difference is 5.00.");
        assertThat(item.invoiceLine()).isNull();
    }

    @ParameterizedTest
    @EnumSource(DiscrepancyCode.class)
    void everyCodeHasItsOwnNextStep(DiscrepancyCode code) {
        Explanation e = ExplanationWriter.explain(run(List.of(line("1", "1", "1", "1", "1", "0")),
                List.of(discrepancy(code.name(), 1, "1.00", "2.00"))));

        assertThat(e.summary()).contains("1 blocking issue, so").contains("until it is corrected");
        assertThat(e.items()).hasSize(1);
        assertThat(e.items().getFirst().code()).isEqualTo(code.name());
        assertThat(e.items().getFirst().nextStep()).isNotBlank()
                .isNotEqualTo("Correct the data, then run matching again.");
        assertThat(e.items().getFirst().cause()).isNotBlank();
    }

    // --- helpers ---

    private static Explanation.Item only(MatchingViews.Line line, String code, String expected, String actual) {
        return ExplanationWriter.explain(run(List.of(line), List.of(discrepancy(code, 1, expected, actual)))).items()
                .getFirst();
    }

    private static MatchingViews.Line line(String invoiced, String price, String ordered, String poPrice,
            String received, String billed) {
        return new MatchingViews.Line(1, 1, new BigDecimal(invoiced), new BigDecimal(price), new BigDecimal(ordered),
                new BigDecimal(poPrice), new BigDecimal(received), new BigDecimal(billed),
                new BigDecimal(received).subtract(new BigDecimal(billed)), "DISCREPANCY");
    }

    private static MatchingViews.Discrepancy discrepancy(String code, Integer line, String expected, String actual) {
        return new MatchingViews.Discrepancy(code, "BLOCKING", line, line, expected, actual, null, "Stored message.");
    }

    private static MatchingViews.Detail run(List<MatchingViews.Line> lines, List<MatchingViews.Discrepancy> found) {
        return new MatchingViews.Detail(null, null, "AP-000007", 2, 1, BigDecimal.ZERO, 1, 0, "MANUAL",
                found.isEmpty() ? "MATCHED" : "EXCEPTION", null, null, lines, found, null, null);
    }
}
