package com.finpilot.matching.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.finpilot.common.money.Money;
import com.finpilot.matching.domain.MatchingInput.InvoiceLine;
import com.finpilot.matching.domain.MatchingInput.Order;
import com.finpilot.matching.domain.MatchingInput.OrderLine;
import com.finpilot.matching.domain.MatchingResult.Discrepancy;
import com.finpilot.matching.domain.MatchingResult.LineResult;
import com.finpilot.matching.domain.MatchingResult.Severity;

/**
 * Deterministic three-way matching, rule version 1 (business-workflows §4, BR-07). A <b>pure function</b> of its
 * input: no database, clock, randomness or AI, so the same input always yields the same result and every result can
 * be explained from the stored snapshot. Money and quantities are compared with {@code compareTo}, never
 * {@code equals} (which would also compare scale).
 *
 * <p>Order of evaluation (each finding names its rule):
 * <ol>
 *   <li>header: M1 PO link → M2 PO open for billing → M3 supplier → M4 currency;</li>
 *   <li>lines, only when a billable PO exists (otherwise every line would just repeat M1/M2): M5 line of this PO →
 *       M6 something received → M7 unbilled received quantity (cumulative over lines billing the same PO line) →
 *       M8 unit price within tolerance;</li>
 *   <li>header arithmetic M9 and duplicate number M10, always.</li>
 * </ol>
 */
public final class MatchingEngine {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private MatchingEngine() {
    }

    public static MatchingResult evaluate(MatchingInput input) {
        List<Discrepancy> found = new ArrayList<>();
        MatchingInput.Invoice invoice = input.invoice();
        Order order = input.order();

        boolean linesCheckable = false;
        if (order == null) {
            found.add(header(DiscrepancyCode.PO_NOT_FOUND, "a purchase order", "none",
                    "The invoice is not linked to a purchase order."));
        }
        else {
            if (!order.billable()) {
                found.add(header(DiscrepancyCode.PO_NOT_ISSUED, "issued", order.status(),
                        order.poNumber() + " is " + order.status().toLowerCase(Locale.ROOT).replace('_', ' ')
                                + "; only issued or received orders can be billed."));
            }
            else {
                linesCheckable = true;
            }
            if (!order.supplierId().equals(invoice.supplierId())) {
                found.add(header(DiscrepancyCode.SUPPLIER_MISMATCH, "the supplier of " + order.poNumber(),
                        "another supplier", "The invoice is from a different supplier than " + order.poNumber() + "."));
            }
            if (!order.currency().equals(invoice.currency())) {
                found.add(header(DiscrepancyCode.CURRENCY_MISMATCH, order.currency(), invoice.currency(),
                        "The invoice is in " + invoice.currency() + " but " + order.poNumber() + " is in "
                                + order.currency() + "."));
            }
        }

        List<LineResult> lines = new ArrayList<>();
        Map<UUID, OrderLine> poLines = order == null ? Map.of()
                : order.lines().stream().collect(Collectors.toMap(OrderLine::id, Function.identity()));
        Map<UUID, BigDecimal> billedOnThisInvoice = new HashMap<>();
        for (InvoiceLine line : invoice.lines()) {
            Optional<OrderLine> poLine = Optional.ofNullable(line.purchaseOrderItemId()).map(poLines::get);
            if (!linesCheckable) {
                lines.add(lineResult(line, poLine.orElse(null), null, null, null, true));
                continue;
            }
            List<Discrepancy> lineFindings = new ArrayList<>();
            if (poLine.isEmpty()) {
                lineFindings.add(line(DiscrepancyCode.LINE_NOT_FOUND, line, null, "a line of " + order.poNumber(),
                        line.purchaseOrderItemId() == null ? "not linked" : "a line of another order",
                        "Invoice line " + line.lineNumber() + (line.purchaseOrderItemId() == null
                                ? " is not linked to a PO line."
                                : " bills a line of another purchase order, not " + order.poNumber() + "."), null));
                found.addAll(lineFindings);
                lines.add(lineResult(line, null, null, null, null, false));
                continue;
            }
            OrderLine po = poLine.get();
            BigDecimal received = input.receivedByPoLine().getOrDefault(po.id(), BigDecimal.ZERO);
            BigDecimal billedElsewhere = input.billedElsewhereByPoLine().getOrDefault(po.id(), BigDecimal.ZERO);
            BigDecimal available = received.subtract(billedElsewhere).max(BigDecimal.ZERO);
            BigDecimal billedHere = billedOnThisInvoice.merge(po.id(), line.quantity(), BigDecimal::add);

            if (received.signum() == 0) {
                lineFindings.add(line(DiscrepancyCode.MISSING_GOODS_RECEIPT, line, po, "> 0 received", "0",
                        "Nothing has been received on PO line " + po.lineNumber() + " yet.", null));
            }
            else if (billedHere.compareTo(available) > 0) {
                lineFindings.add(line(DiscrepancyCode.QUANTITY_EXCEEDS_RECEIPTS, line, po, qty(available),
                        qty(billedHere), "Invoiced " + qty(billedHere) + " but only " + qty(available)
                                + " received and not yet billed" + (billedElsewhere.signum() > 0
                                        ? " (" + qty(received) + " received, " + qty(billedElsewhere)
                                                + " billed on other invoices)."
                                        : "."), null));
            }
            if (!withinTolerance(line.unitPrice(), po.unitPrice(), input.priceTolerancePercent())) {
                lineFindings.add(line(DiscrepancyCode.UNIT_PRICE_MISMATCH, line, po, price(po.unitPrice()),
                        price(line.unitPrice()), "Unit price " + price(line.unitPrice()) + " differs from the "
                                + "ordered " + price(po.unitPrice()) + (input.priceTolerancePercent().signum() == 0
                                        ? " (no tolerance)." : " by more than "
                                                + input.priceTolerancePercent().stripTrailingZeros().toPlainString()
                                                + " %."),
                        input.priceTolerancePercent()));
            }
            found.addAll(lineFindings);
            lines.add(lineResult(line, po, received, billedElsewhere, available, lineFindings.isEmpty()));
        }

        BigDecimal linesTotal = Money.sum(invoice.lines().stream().map(InvoiceLine::lineAmount).toList());
        BigDecimal statedSum = invoice.subtotalAmount().add(invoice.taxAmount());
        if (linesTotal.compareTo(invoice.subtotalAmount()) != 0) {
            found.add(header(DiscrepancyCode.TOTAL_MISMATCH, amount(linesTotal), amount(invoice.subtotalAmount()),
                    "The lines add up to " + amount(linesTotal) + " but the stated subtotal is "
                            + amount(invoice.subtotalAmount()) + totalSuffix(statedSum, invoice.totalAmount())));
        }
        else if (statedSum.compareTo(invoice.totalAmount()) != 0) {
            found.add(header(DiscrepancyCode.TOTAL_MISMATCH, amount(statedSum), amount(invoice.totalAmount()),
                    "Subtotal + tax is " + amount(statedSum) + " but the stated total is "
                            + amount(invoice.totalAmount()) + "."));
        }

        if (!input.duplicateReferences().isEmpty()) {
            found.add(header(DiscrepancyCode.DUPLICATE_INVOICE, "a unique invoice number",
                    String.join(", ", input.duplicateReferences()),
                    "The same supplier invoice number is already used on " + String.join(", ",
                            input.duplicateReferences()) + "."));
        }
        return new MatchingResult(lines, found);
    }

    /** |invoice − po| ≤ po × tolerance / 100; with 0 % the prices must be equal. */
    static boolean withinTolerance(BigDecimal invoicePrice, BigDecimal poPrice, BigDecimal tolerancePercent) {
        BigDecimal allowed = poPrice.multiply(tolerancePercent).divide(HUNDRED, 8, RoundingMode.HALF_UP);
        return invoicePrice.subtract(poPrice).abs().compareTo(allowed) <= 0;
    }

    private static String totalSuffix(BigDecimal statedSum, BigDecimal total) {
        return statedSum.compareTo(total) != 0 ? "; subtotal + tax (" + amount(statedSum)
                + ") also differs from the stated total (" + amount(total) + ")." : ".";
    }

    private static Discrepancy header(DiscrepancyCode code, String expected, String actual, String message) {
        return new Discrepancy(code, Severity.BLOCKING, null, null, fit(expected, 100), fit(actual, 100), null,
                fit(message, 300));
    }

    /** Values and messages are stored in bounded columns (varchar 100 / 300). */
    private static String fit(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }

    private static Discrepancy line(DiscrepancyCode code, InvoiceLine line, OrderLine po, String expected,
            String actual, String message, BigDecimal tolerance) {
        return new Discrepancy(code, Severity.BLOCKING, line.lineNumber(), po == null ? null : po.lineNumber(),
                fit(expected, 100), fit(actual, 100), tolerance, fit(message, 300));
    }

    private static LineResult lineResult(InvoiceLine line, OrderLine po, BigDecimal received, BigDecimal billed,
            BigDecimal available, boolean matched) {
        return new LineResult(line.lineNumber(), line.invoiceItemId(), po == null ? null : po.id(),
                po == null ? null : po.lineNumber(), line.quantity(), line.unitPrice(),
                po == null ? null : po.quantity(), po == null ? null : po.unitPrice(), received, billed, available,
                matched);
    }

    private static String qty(BigDecimal value) {
        return Money.formatQuantity(value);
    }

    private static String price(BigDecimal value) {
        return Money.formatUnitPrice(value);
    }

    private static String amount(BigDecimal value) {
        return Money.formatAmount(value);
    }
}
