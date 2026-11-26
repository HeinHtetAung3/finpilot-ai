package com.finpilot.ai.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

import com.finpilot.ai.domain.Explanation.Item;
import com.finpilot.common.money.Money;
import com.finpilot.matching.application.MatchingViews;

/**
 * Explains a stored matching run with fixed sentences and arithmetic on the values the run compared (BigDecimal only).
 * Deterministic, always available, and the only source of facts for the optional AI wording. It describes the result
 * and changes nothing.
 */
public final class ExplanationWriter {

    private ExplanationWriter() {
    }

    public static Explanation explain(MatchingViews.Detail run) {
        int count = run.discrepancies().size();
        String subject = "Matching run " + run.runNumber() + " of " + run.invoiceReference();
        if (count == 0) {
            return new Explanation(subject + " found no issues: the invoice, the purchase order and the receipts agreed.",
                    List.of());
        }
        return new Explanation(subject + " found " + count + (count == 1 ? " blocking issue" : " blocking issues")
                + ", so the invoice cannot be submitted until " + (count == 1 ? "it is" : "they are") + " corrected.",
                run.discrepancies().stream().map(d -> item(run, d)).toList());
    }

    private static Item item(MatchingViews.Detail run, MatchingViews.Discrepancy d) {
        MatchingViews.Line line = run.lines().stream()
                .filter(l -> Objects.equals(l.invoiceLineNumber(), d.invoiceLineNumber())).findFirst().orElse(null);
        return switch (d.code()) {
            case "QUANTITY_EXCEEDS_RECEIPTS" -> quantity(d, line);
            case "UNIT_PRICE_MISMATCH" -> price(d, line);
            case "MISSING_GOODS_RECEIPT" -> of(d, "Nothing has been received on purchase order line "
                    + d.purchaseOrderLineNumber() + (line == null ? "" : ", so none of the "
                            + number(line.invoicedQuantity()) + " billed on invoice line " + d.invoiceLineNumber()
                            + " can be matched") + ".",
                    "Record the goods receipt when the delivery has arrived, then run matching again.");
            case "TOTAL_MISMATCH" -> of(d, d.message() + " The difference is "
                    + money(new BigDecimal(d.expectedValue()).subtract(new BigDecimal(d.actualValue())).abs()) + ".",
                    "Compare the lines, subtotal, tax and total with the document. Correct a typing mistake, or ask the "
                            + "supplier for a corrected invoice.");
            case "PO_NOT_FOUND" -> of(d, d.message(),
                    "Link the invoice to the purchase order it bills, then run matching again.");
            case "PO_NOT_ISSUED" -> of(d, d.message(),
                    "Choose an issued or received purchase order, or issue this one first.");
            case "SUPPLIER_MISMATCH" -> of(d, d.message(),
                    "Check whether the supplier or the purchase order was chosen wrongly.");
            case "CURRENCY_MISMATCH" -> of(d, d.message(),
                    "Correct the currency if it was entered wrongly; otherwise contact the supplier.");
            case "LINE_NOT_FOUND" -> of(d, d.message(),
                    "Link the invoice line to a line of the invoice's purchase order.");
            case "DUPLICATE_INVOICE" -> of(d, d.message(),
                    "Compare the two invoices with the document and discard this draft if it is a duplicate.");
            default -> of(d, d.message(), "Correct the data, then run matching again.");
        };
    }

    private static Item quantity(MatchingViews.Discrepancy d, MatchingViews.Line line) {
        BigDecimal available = new BigDecimal(d.expectedValue());
        BigDecimal billed = new BigDecimal(d.actualValue());
        BigDecimal over = billed.subtract(available);
        String cause = "Invoice line " + d.invoiceLineNumber() + " brings the quantity billed on purchase order line "
                + d.purchaseOrderLineNumber() + " to " + number(billed) + ", but only " + number(available)
                + " can be billed, so " + number(over) + " are too many.";
        BigDecimal previously = line == null || line.previouslyBilledQuantity() == null ? BigDecimal.ZERO
                : line.previouslyBilledQuantity();
        if (previously.signum() > 0) {
            cause += " " + number(line.receivedQuantity()) + " were received and " + number(previously) + " are already billed on other invoices.";
        }
        BigDecimal ordered = line == null ? null : line.orderedQuantity();
        String next;
        if (available.signum() == 0) {
            next = "Check whether this delivery was already billed on another invoice before you change anything.";
        }
        else if (ordered != null && billed.add(previously).compareTo(ordered) > 0) {
            next = "Only " + number(ordered) + " were ordered, so a further receipt cannot cover it. Correct the quantity "
                    + "if it was entered wrongly, or ask the supplier for a corrected invoice.";
        }
        else {
            next = "If the missing " + number(over) + " were delivered, record the receipt; otherwise correct the invoiced "
                    + "quantity. Then run matching again.";
        }
        return of(d, cause, next);
    }

    private static Item price(MatchingViews.Discrepancy d, MatchingViews.Line line) {
        BigDecimal ordered = new BigDecimal(d.expectedValue());
        BigDecimal invoiced = new BigDecimal(d.actualValue());
        BigDecimal difference = invoiced.subtract(ordered);
        String direction = difference.signum() > 0 ? "more" : "less";
        StringBuilder cause = new StringBuilder("Invoice line " + d.invoiceLineNumber() + " charges " + price(invoiced)
                + " per unit, but the order says " + price(ordered) + ". That is " + price(difference.abs()));
        if (ordered.signum() > 0) {
            cause.append(" (").append(number(difference.abs().multiply(new BigDecimal("100"))
                    .divide(ordered, 2, RoundingMode.HALF_UP))).append("%)");
        }
        cause.append(' ').append(direction).append(" per unit");
        if (line != null) {
            BigDecimal effect = Money.lineAmount(line.invoicedQuantity(), invoiced)
                    .subtract(Money.lineAmount(line.invoicedQuantity(), ordered)).abs();
            cause.append(" and ").append(money(effect)).append(' ').append(direction).append(" for ")
                    .append(number(line.invoicedQuantity()));
        }
        return of(d, cause.append('.').toString(), "Correct the price if it was entered wrongly; otherwise ask the "
                + "supplier for a corrected invoice.");
    }

    private static Item of(MatchingViews.Discrepancy d, String cause, String nextStep) {
        return new Item(d.code(), d.invoiceLineNumber(), cause, nextStep);
    }

    /** 10.000 → 10, 2.500 → 2.5. */
    private static String number(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private static String money(BigDecimal value) {
        return Money.formatAmount(value);
    }

    /** At least two decimals, more only when needed: 105.0000 → 105.00, 0.3335 → 0.3335. */
    private static String price(BigDecimal value) {
        BigDecimal plain = value.stripTrailingZeros();
        return plain.scale() < 2 ? plain.setScale(2).toPlainString() : plain.toPlainString();
    }
}
