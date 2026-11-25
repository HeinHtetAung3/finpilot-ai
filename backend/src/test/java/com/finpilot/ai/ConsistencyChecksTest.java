package com.finpilot.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import com.finpilot.ai.domain.ConsistencyChecks;
import com.finpilot.ai.domain.ConsistencyChecks.KnownRecords;
import com.finpilot.ai.domain.ExtractionSchema.Field;

/** Confidence is only ever lowered, values never change. */
class ConsistencyChecksTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 25);
    private static final KnownRecords KNOWN = new KnownRecords(true, true);

    @Test
    void aConsistentReadingIsLeftAlone() {
        List<Field> fields = fields(Map.of());

        assertThat(ConsistencyChecks.apply(fields, KNOWN, TODAY)).isEqualTo(fields);
    }

    @Test
    void linesThatDoNotAddUpMakeQuantitiesPricesAndSubtotalDoubtful() {
        assertThat(lowered(Map.of("lines[0].quantity", "8"), KNOWN)).containsExactly("lines[0].quantity",
                "lines[0].unitPrice", "lines[1].quantity", "lines[1].unitPrice", "subtotalAmount");
    }

    @Test
    void totalsThatDoNotAddUpAreDoubtful() {
        assertThat(lowered(Map.of("totalAmount", "150.01"), KNOWN))
                .containsExactly("subtotalAmount", "taxAmount", "totalAmount");
    }

    @Test
    void unknownRecordsAndImpossibleDatesAreDoubtful() {
        assertThat(lowered(Map.of(), new KnownRecords(false, true))).containsExactly("supplierName");
        assertThat(lowered(Map.of(), new KnownRecords(true, false))).containsExactly("purchaseOrderNumber");
        assertThat(lowered(Map.of("invoiceDate", "2026-11-27", "dueDate", "2026-12-27"), KNOWN))
                .containsExactly("invoiceDate");
        assertThat(lowered(Map.of("invoiceDate", "2026-11-26", "dueDate", "2026-12-27"), KNOWN))
                .as("time zones").isEmpty();
        assertThat(lowered(Map.of("dueDate", "2026-01-01"), KNOWN)).containsExactly("dueDate", "invoiceDate");
    }

    @Test
    void missingValuesAreNotHeldAgainstTheOthersAndRoundingMatchesTheInvoiceRules() {
        assertThat(ConsistencyChecks.apply(without("taxAmount"), KNOWN, TODAY)).isEqualTo(without("taxAmount"));
        assertThat(ConsistencyChecks.apply(without("lines[1].quantity"), KNOWN, TODAY))
                .isEqualTo(without("lines[1].quantity"));
        // 3 × 0.333 = 0.999 → 1.00 (HALF_UP), like a line amount of the invoice module
        assertThat(lowered(Map.of("lines[0].quantity", "3", "lines[0].unitPrice", "0.333", "lines[1].quantity", "1",
                "lines[1].unitPrice", "99", "subtotalAmount", "100.00", "taxAmount", "50.00"), KNOWN)).isEmpty();
    }

    @Test
    void confidenceIsNeverRaised() {
        List<Field> low = fields(Map.of("lines[0].quantity", "8")).stream()
                .map(f -> new Field(f.path(), f.value(), new BigDecimal("0.200"))).toList();
        List<Field> none = low.stream().map(f -> new Field(f.path(), f.value(), null)).toList();

        assertThat(ConsistencyChecks.apply(low, new KnownRecords(false, false), TODAY)).isEqualTo(low);
        assertThat(ConsistencyChecks.apply(none, new KnownRecords(false, false), TODAY)).isEqualTo(none);
    }

    private static TreeSet<String> lowered(Map<String, String> changed, KnownRecords known) {
        List<Field> before = fields(changed);
        List<Field> after = ConsistencyChecks.apply(before, known, TODAY);
        TreeSet<String> paths = new TreeSet<>();
        for (int i = 0; i < before.size(); i++) {
            assertThat(after.get(i).path()).isEqualTo(before.get(i).path());
            assertThat(after.get(i).value()).as("values never change").isEqualTo(before.get(i).value());
            if (after.get(i).confidence().compareTo(before.get(i).confidence()) != 0) {
                assertThat(after.get(i).confidence()).isLessThan(new BigDecimal("0.7"));
                paths.add(after.get(i).path());
            }
        }
        return paths;
    }

    private static List<Field> without(String path) {
        return fields(Map.of()).stream().map(f -> f.path().equals(path) ? new Field(path, null, null) : f).toList();
    }

    private static List<Field> fields(Map<String, String> changed) {
        String[][] base = {{"supplierName", "Harbor"}, {"purchaseOrderNumber", "PO-000001"},
                {"invoiceNumber", "H-1"}, {"invoiceDate", "2026-11-01"}, {"dueDate", "2026-12-01"},
                {"currency", "USD"}, {"subtotalAmount", "125.00"}, {"taxAmount", "25.00"},
                {"totalAmount", "150.00"}, {"lines[0].description", "A"}, {"lines[0].quantity", "10"},
                {"lines[0].unitPrice", "10.00"}, {"lines[1].description", "B"}, {"lines[1].quantity", "2"},
                {"lines[1].unitPrice", "12.5"}};
        List<Field> fields = new ArrayList<>();
        for (String[] f : base) {
            fields.add(new Field(f[0], changed.getOrDefault(f[0], f[1]), new BigDecimal("0.950")));
        }
        return fields;
    }
}
