package com.finpilot.ai.domain;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.finpilot.invoice.domain.InvoiceDraft;

/**
 * What the human did with each extracted value, derived by comparing it with the confirmed invoice (nobody has to tick
 * boxes, and the record cannot claim a value was accepted when it was changed).
 */
public final class FieldReview {

    private FieldReview() {
    }

    public enum State {
        /** Confirmed as read. */
        ACCEPTED,
        /** Confirmed with another value (also: not found, entered by hand). */
        CORRECTED,
        /** A value was read, but the confirmed invoice has none. */
        REJECTED
    }

    /** {@code correctedValue} is set exactly for {@link State#CORRECTED}. */
    public record Outcome(State state, String correctedValue) {
    }

    /** The confirmed values by field path, as text. */
    public static Map<String, String> confirmedValues(InvoiceDraft draft, String supplierName, String poNumber) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("supplierName", supplierName);
        values.put("purchaseOrderNumber", poNumber);
        values.put("invoiceNumber", draft.invoiceNumber());
        values.put("invoiceDate", draft.invoiceDate().toString());
        values.put("dueDate", draft.dueDate() == null ? null : draft.dueDate().toString());
        values.put("currency", draft.currency().name());
        values.put("subtotalAmount", draft.subtotalAmount().toPlainString());
        values.put("taxAmount", draft.taxAmount().toPlainString());
        values.put("totalAmount", draft.totalAmount().toPlainString());
        List<InvoiceDraft.Line> lines = draft.lines();
        for (int i = 0; i < lines.size(); i++) {
            values.put("lines[" + i + "].description", lines.get(i).description());
            values.put("lines[" + i + "].quantity", lines.get(i).quantity().toPlainString());
            values.put("lines[" + i + "].unitPrice", lines.get(i).unitPrice().toPlainString());
        }
        return values;
    }

    /** Not found and left empty counts as accepted: the human agreed that the document has no such value. */
    public static Outcome review(String path, String extracted, String confirmed) {
        if (confirmed == null) {
            return extracted == null ? new Outcome(State.ACCEPTED, null) : new Outcome(State.REJECTED, null);
        }
        if (extracted != null && same(path, extracted, confirmed)) {
            return new Outcome(State.ACCEPTED, null);
        }
        return new Outcome(State.CORRECTED, confirmed);
    }

    private static boolean same(String path, String extracted, String confirmed) {
        if (path.endsWith("Amount") || path.endsWith(".quantity") || path.endsWith(".unitPrice")) {
            return new BigDecimal(extracted).compareTo(new BigDecimal(confirmed)) == 0;
        }
        if (path.equals("supplierName") || path.equals("purchaseOrderNumber")) {
            return extracted.equalsIgnoreCase(confirmed);
        }
        return extracted.equals(confirmed);
    }
}
