package com.finpilot.ai.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.finpilot.ai.domain.ExtractionSchema.Field;
import com.finpilot.common.money.Money;

/**
 * Deterministic checks on a reading. A language model judges its own certainty, so its confidence is not proof: where
 * the values contradict each other, the calendar or this workspace's records, confidence is lowered to LOW and a human
 * must look. The checks never raise confidence and never change a value.
 */
public final class ConsistencyChecks {

    /** Below the MEDIUM limit, so the value must be checked by hand. */
    static final BigDecimal DOUBTFUL = new BigDecimal("0.600");

    private ConsistencyChecks() {
    }

    /** Facts of the workspace, looked up after the reading; they are never sent to a provider. */
    public record KnownRecords(boolean supplierKnown, boolean orderKnown) {
    }

    public static List<Field> apply(List<Field> fields, KnownRecords known, LocalDate today) {
        Map<String, String> values = new HashMap<>();
        fields.forEach(f -> values.put(f.path(), f.value()));
        Set<String> doubtful = new HashSet<>();

        if (!known.supplierKnown()) {
            doubtful.add("supplierName");
        }
        if (!known.orderKnown()) {
            doubtful.add("purchaseOrderNumber");
        }
        checkLines(fields, values, doubtful);
        checkTotals(values, doubtful);
        checkDates(values, doubtful, today);

        return fields.stream()
                .map(f -> doubtful.contains(f.path()) && f.value() != null && f.confidence() != null
                        && f.confidence().compareTo(DOUBTFUL) > 0 ? new Field(f.path(), f.value(), DOUBTFUL) : f)
                .toList();
    }

    /** Σ quantity × unit price must be the subtotal; only checked when everything was read. */
    private static void checkLines(List<Field> fields, Map<String, String> values, Set<String> doubtful) {
        String subtotal = values.get("subtotalAmount");
        BigDecimal sum = BigDecimal.ZERO;
        int lines = 0;
        for (; values.containsKey("lines[" + lines + "].quantity"); lines++) {
            String quantity = values.get("lines[" + lines + "].quantity");
            String price = values.get("lines[" + lines + "].unitPrice");
            if (quantity == null || price == null) {
                return;
            }
            sum = sum.add(Money.lineAmount(new BigDecimal(quantity), new BigDecimal(price)));
        }
        if (lines > 0 && subtotal != null && sum.compareTo(new BigDecimal(subtotal)) != 0) {
            doubtful.add("subtotalAmount");
            fields.stream().map(Field::path)
                    .filter(path -> path.endsWith(".quantity") || path.endsWith(".unitPrice"))
                    .forEach(doubtful::add);
        }
    }

    private static void checkTotals(Map<String, String> values, Set<String> doubtful) {
        String subtotal = values.get("subtotalAmount");
        String tax = values.get("taxAmount");
        String total = values.get("totalAmount");
        if (subtotal != null && tax != null && total != null
                && new BigDecimal(subtotal).add(new BigDecimal(tax)).compareTo(new BigDecimal(total)) != 0) {
            doubtful.addAll(Set.of("subtotalAmount", "taxAmount", "totalAmount"));
        }
    }

    private static void checkDates(Map<String, String> values, Set<String> doubtful, LocalDate today) {
        LocalDate invoiceDate = date(values.get("invoiceDate"));
        LocalDate dueDate = date(values.get("dueDate"));
        // One day of slack for time zones.
        if (invoiceDate != null && invoiceDate.isAfter(today.plusDays(1))) {
            doubtful.add("invoiceDate");
        }
        if (invoiceDate != null && dueDate != null && dueDate.isBefore(invoiceDate)) {
            doubtful.addAll(Set.of("invoiceDate", "dueDate"));
        }
    }

    private static LocalDate date(String value) {
        return value == null ? null : LocalDate.parse(value);
    }
}
