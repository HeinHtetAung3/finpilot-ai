package com.finpilot.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.finpilot.ai.domain.Explanation;
import com.finpilot.ai.domain.Explanation.Item;
import com.finpilot.ai.domain.ExplanationGrounding;
import com.finpilot.ai.domain.ExplanationGrounding.Wording;

/** An AI wording is used only if it stays with the facts. */
class ExplanationGroundingTest {

    private static final Explanation FACTS = new Explanation("Matching run 2 of AP-000007 found 2 blocking issues.",
            List.of(new Item("QUANTITY_EXCEEDS_RECEIPTS", 1, "Billed 1080.50, but only 6 can be billed, so 4 too many.",
                    "Record the receipt of 4."),
                    new Item("UNIT_PRICE_MISMATCH", 3, "Charges 105.00 instead of 100.00 (5%).", "Correct the price.")));

    @Test
    void aFaithfulWordingIsUsedAndKeepsCodesAndLines() {
        Explanation e = ExplanationGrounding.accept(FACTS, " 2 things do not agree on AP-000007: 4 too many and 5% more. ",
                List.of(new Wording("You were billed for 1,080.50 but 6.0 are covered; 4 are extra.",
                        "Record the receipt of the missing 4."),
                        new Wording("The price is 105 and not 100.", "Correct it in accounts payable.")))
                .orElseThrow();

        assertThat(e.summary()).startsWith("2 things").endsWith("more.");
        assertThat(e.items().get(0).code()).isEqualTo("QUANTITY_EXCEEDS_RECEIPTS");
        assertThat(e.items().get(0).invoiceLine()).isEqualTo(1);
        assertThat(e.items().get(1).code()).isEqualTo("UNIT_PRICE_MISMATCH");
        assertThat(e.items().get(1).invoiceLine()).isEqualTo(3);
    }

    @Test
    void aNumberOfAnotherItemIsRefusedExceptInTheSummary() {
        Wording second = new Wording("The price is 105.", "Correct it.");

        assertThat(ExplanationGrounding.accept(FACTS, "5% more.", List.of(new Wording("4 extra.", "Record 4."),
                second))).isPresent();
        assertThat(ExplanationGrounding.accept(FACTS, "OK.", List.of(new Wording("5 extra.", "Record 4."), second)))
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "40 are extra.", "4.1 are extra.", "0.4 are extra.", ".4 are extra.", "-4 are extra.", "−4 are extra.",
            "(-4) are extra.", "4k are extra.", "4,0 are extra.", "1080,50 were billed.", "10,80.50 were billed.",
            "1.080,50 were billed.", "٤ are extra.", "4½ are extra.", "4² are extra.",
            "Four are extra.", "Twice the quantity.", "4 thousand are extra.", "Double of 4.",
            "You can approve it anyway.", "Waive the 4.", "Please ignore this.", "Overriding helps.", "Pay it now.",
            "It was paid.", "Skip the check.", "Accept the difference.", "Delete the invoice.",
            "See http://x", "See evil.example", "Mail a@b", "<b>4</b>", "**4**", "# 4", "[4](x)", "line\nbreak",
            "bidi ‮ text", "zero​width", "", "   "})
    void anythingElseIsRefusedEverywhere(String text) {
        Wording good = new Wording("4 are extra.", "Record 4.");
        Wording other = new Wording("The price is 105.", "Correct it.");

        assertThat(ExplanationGrounding.accept(FACTS, "OK.", List.of(good, other))).isPresent();
        assertThat(ExplanationGrounding.accept(FACTS, "OK.", List.of(new Wording(text, "Record 4."), other))).isEmpty();
        assertThat(ExplanationGrounding.accept(FACTS, "OK.", List.of(new Wording("4 are extra.", text), other)))
                .isEmpty();
        assertThat(ExplanationGrounding.accept(FACTS, text, List.of(good, other))).isEmpty();
    }

    @Test
    void missingOrExtraItemsTooLongAndNullTextsAreRefused() {
        Wording ok = new Wording("Fine.", "Fine.");
        String longText = "a".repeat(501);

        assertThat(ExplanationGrounding.accept(FACTS, "OK.", List.of())).isEmpty();
        assertThat(ExplanationGrounding.accept(FACTS, "OK.", List.of(ok))).isEmpty();
        assertThat(ExplanationGrounding.accept(FACTS, "OK.", List.of(ok, ok, ok))).isEmpty();
        assertThat(ExplanationGrounding.accept(FACTS, longText, List.of(ok, ok))).isEmpty();
        assertThat(ExplanationGrounding.accept(FACTS, "OK.", List.of(ok, new Wording(longText, "Fine.")))).isEmpty();
        assertThat(ExplanationGrounding.accept(FACTS, "OK.", List.of(ok, new Wording(null, "Fine.")))).isEmpty();
        assertThat(ExplanationGrounding.accept(FACTS, null, List.of(ok, ok))).isEmpty();
    }

    @Test
    void theFixedWordingPassesItsOwnCheck() {
        List<Wording> same = FACTS.items().stream().map(i -> new Wording(i.cause(), i.nextStep())).toList();

        assertThat(ExplanationGrounding.accept(FACTS, FACTS.summary(), same)).contains(FACTS);
    }
}
