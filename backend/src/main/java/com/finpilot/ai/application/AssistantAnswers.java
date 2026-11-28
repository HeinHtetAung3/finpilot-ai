package com.finpilot.ai.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import com.finpilot.ai.domain.AssistantIntent;
import com.finpilot.apexception.application.ExceptionService;
import com.finpilot.common.money.Money;
import com.finpilot.invoice.application.InvoiceService;
import com.finpilot.invoice.application.InvoiceViews;
import com.finpilot.invoice.domain.InvoiceStatus;
import com.finpilot.purchaseorder.application.PurchaseOrderService;
import com.finpilot.purchaseorder.application.PurchaseOrderViews;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.supplier.application.SupplierService;
import com.finpilot.supplier.application.SupplierView;

/**
 * Answers the fixed question types from the same workspace-scoped read services as the API (security-design §13). The
 * wording and every figure come from here, never from a model; amounts are summed per currency with BigDecimal.
 */
@Component
class AssistantAnswers {

    static final int DUE_WITHIN_DAYS = 14;
    private static final int MAX_ROWS = 100;
    private static final int MAX_LISTED = 10;
    private static final Pageable FIRST = PageRequest.of(0, MAX_ROWS);
    private static final Set<InvoiceStatus> OPEN = EnumSet.of(InvoiceStatus.DRAFT, InvoiceStatus.PENDING_APPROVAL,
            InvoiceStatus.APPROVED);
    static final String EXAMPLES = "For example: \"Which invoices are blocked and why?\", \"What is waiting for "
            + "approval?\", \"What is due soon?\", \"What is the status of AP-000002?\" or \"Show the invoices of "
            + "Copperfield Logistics\".";
    private static final Map<String, String> REASONS = Map.of(
            "PO_NOT_FOUND", "no purchase order",
            "PO_NOT_ISSUED", "purchase order not open for billing",
            "SUPPLIER_MISMATCH", "different supplier",
            "CURRENCY_MISMATCH", "different currency",
            "LINE_NOT_FOUND", "line not on the order",
            "MISSING_GOODS_RECEIPT", "nothing received yet",
            "QUANTITY_EXCEEDS_RECEIPTS", "billed more than received",
            "UNIT_PRICE_MISMATCH", "price differs from the order",
            "TOTAL_MISMATCH", "amounts do not add up",
            "DUPLICATE_INVOICE", "possible duplicate");

    private final InvoiceService invoices;
    private final ExceptionService exceptions;
    private final PurchaseOrderService orders;
    private final SupplierService suppliers;
    private final Clock clock;

    AssistantAnswers(InvoiceService invoices, ExceptionService exceptions, PurchaseOrderService orders,
            SupplierService suppliers, Clock clock) {
        this.invoices = invoices;
        this.exceptions = exceptions;
        this.orders = orders;
        this.suppliers = suppliers;
        this.clock = clock;
    }

    record Source(String entityType, UUID entityId, String label) {
    }

    /** {@code outcome}: ANSWERED, NOT_FOUND or DECLINED. */
    record Reply(String outcome, String answer, List<Source> sources) {
    }

    Reply answer(DemoPrincipal principal, AssistantIntent intent, String reference) {
        return switch (intent) {
            case BLOCKED_INVOICES -> blocked(principal);
            case PENDING_APPROVALS -> pending(principal);
            case DUE_SOON -> dueSoon(principal);
            case INVOICE_STATUS -> invoice(principal, reference);
            case PURCHASE_ORDER_STATUS -> order(principal, reference);
            case SUPPLIER_INVOICES -> supplier(principal, reference);
            case UNSUPPORTED_REQUEST -> new Reply("DECLINED", "I only report what the data of this demo workspace "
                    + "shows. I cannot take actions or recommend decisions such as approving, rejecting or paying an "
                    + "invoice; those stay with the people and rules of the workflow. " + EXAMPLES, List.of());
            case OUT_OF_SCOPE -> new Reply("DECLINED", "I can only answer questions about the invoices, purchase "
                    + "orders, suppliers, exceptions and approvals of this demo workspace. " + EXAMPLES, List.of());
        };
    }

    /**
     * The workspace's supplier that the text names: it contains the supplier's name or code, or is a part of the name
     * of at least four characters ("Copperfield"). The longest name wins; a tie means it is unclear.
     */
    Optional<SupplierView> supplierIn(DemoPrincipal principal, String text) {
        String t = text.strip().toLowerCase(Locale.ROOT);
        List<SupplierView> hits = suppliers.list(principal, null, null, null, FIRST).getContent().stream()
                .filter(s -> t.contains(s.name().toLowerCase(Locale.ROOT))
                        || java.util.regex.Pattern.compile("\\b" + java.util.regex.Pattern.quote(
                                s.supplierCode().toLowerCase(Locale.ROOT)) + "\\b").matcher(t).find()
                        || t.length() >= 4 && s.name().toLowerCase(Locale.ROOT).contains(t)
                        || containsWord(t, s.name().toLowerCase(Locale.ROOT).split("[\\s,.]+")[0]))
                .sorted(Comparator.comparingInt((SupplierView s) -> s.name().length()).reversed())
                .toList();
        return hits.isEmpty() || hits.size() > 1 && hits.get(0).name().length() == hits.get(1).name().length()
                ? Optional.empty() : Optional.of(hits.get(0));
    }

    /** A distinctive first word of a name ("copperfield"), as a whole word of the text. */
    private static boolean containsWord(String text, String word) {
        return word.length() >= 4 && java.util.regex.Pattern.compile("\\b" + java.util.regex.Pattern.quote(word)
                + "\\b").matcher(text).find();
    }

    private Reply blocked(DemoPrincipal principal) {
        Map<String, List<ExceptionService.Summary>> byInvoice = exceptions.list(principal, "OPEN", null, null, FIRST)
                .getContent().stream()
                .collect(Collectors.groupingBy(ExceptionService.Summary::invoiceReference, TreeMap::new,
                        Collectors.toList()));
        if (byInvoice.isEmpty()) {
            return new Reply("ANSWERED", "No invoice is blocked: there are no open exceptions.", List.of());
        }
        List<String> parts = new ArrayList<>();
        List<Source> sources = new ArrayList<>();
        byInvoice.forEach((ref, found) -> {
            parts.add(ref + " (" + found.stream().map(e -> REASONS.getOrDefault(e.code(), e.code())
                    + (e.invoiceLineNumber() == null ? "" : ", line " + e.invoiceLineNumber()))
                    .collect(Collectors.joining("; ")) + ")");
            sources.add(new Source("INVOICE", found.get(0).invoiceId(), ref));
        });
        int count = byInvoice.size();
        return new Reply("ANSWERED", count + (count == 1 ? " invoice is" : " invoices are") + " blocked by open "
                + "exceptions: " + listed(parts) + ". An exception clears when the data is corrected and matching "
                + "runs again.", limit(sources));
    }

    private Reply pending(DemoPrincipal principal) {
        List<InvoiceViews.Summary> waiting = invoices.list(principal, InvoiceStatus.PENDING_APPROVAL, null, null, null,
                FIRST).getContent().stream().sorted(Comparator.comparing(InvoiceViews.Summary::reference)).toList();
        if (waiting.isEmpty()) {
            return new Reply("ANSWERED", "No invoice is waiting for approval.", List.of());
        }
        return new Reply("ANSWERED", waiting.size() + (waiting.size() == 1 ? " invoice is" : " invoices are")
                + " waiting for approval: " + listed(waiting.stream().map(this::described).toList()) + ". In all: "
                + totals(waiting) + ".", sources(waiting));
    }

    private Reply dueSoon(DemoPrincipal principal) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        LocalDate until = today.plusDays(DUE_WITHIN_DAYS);
        List<InvoiceViews.Summary> due = invoices.list(principal, null, null, null, null, FIRST).getContent().stream()
                .filter(i -> OPEN.contains(i.status()) && i.dueDate() != null && !i.dueDate().isAfter(until))
                .sorted(Comparator.comparing(InvoiceViews.Summary::dueDate).thenComparing(InvoiceViews.Summary::reference))
                .toList();
        if (due.isEmpty()) {
            return new Reply("ANSWERED", "No open invoice is overdue or due in the next " + DUE_WITHIN_DAYS
                    + " days (until " + until + ").", List.of());
        }
        List<String> parts = due.stream().map(i -> described(i) + (i.dueDate().isBefore(today)
                ? ", overdue since " + i.dueDate() : ", due " + i.dueDate())).toList();
        return new Reply("ANSWERED", due.size() + " open " + (due.size() == 1 ? "invoice is" : "invoices are")
                + " overdue or due by " + until + ": " + listed(parts) + ". In all: " + totals(due) + ". Open means "
                + "draft, waiting for approval or approved, not yet payment-ready.", sources(due));
    }

    private Reply invoice(DemoPrincipal principal, String reference) {
        Optional<InvoiceViews.Summary> found = invoices.list(principal, null, null, null, reference, FIRST)
                .getContent().stream().filter(i -> i.reference().equalsIgnoreCase(reference)).findFirst();
        if (found.isEmpty()) {
            return new Reply("NOT_FOUND", "There is no invoice " + reference + " in this demo workspace.", List.of());
        }
        InvoiceViews.Summary i = found.get();
        List<ExceptionService.Summary> open = exceptions.list(principal, "OPEN", null, i.id(), FIRST).getContent();
        StringBuilder text = new StringBuilder(described(i)).append(" is ").append(status(i.status()))
                .append(i.dueDate() == null ? "" : ", due " + i.dueDate()).append(". Matching: ")
                .append(matchStatus(i.matchStatus().name())).append('.');
        if (!open.isEmpty()) {
            text.append(' ').append(open.size()).append(open.size() == 1 ? " open exception: " : " open exceptions: ")
                    .append(open.stream().map(e -> REASONS.getOrDefault(e.code(), e.code())
                            + (e.invoiceLineNumber() == null ? "" : " (line " + e.invoiceLineNumber() + ")"))
                            .collect(Collectors.joining("; ")))
                    .append(". It cannot be submitted until they are cleared.");
        }
        return new Reply("ANSWERED", text.toString(), List.of(source(i)));
    }

    private Reply order(DemoPrincipal principal, String number) {
        Optional<PurchaseOrderViews.Summary> found = orders.list(principal, null, null, number, FIRST).getContent()
                .stream().filter(o -> o.poNumber().equalsIgnoreCase(number)).findFirst();
        if (found.isEmpty()) {
            return new Reply("NOT_FOUND", "There is no purchase order " + number + " in this demo workspace.",
                    List.of());
        }
        PurchaseOrderViews.Summary o = found.get();
        String text = o.poNumber() + " to " + o.supplier().name() + " for " + o.currency() + " "
                + Money.formatAmount(o.totalAmount()) + " (" + o.lineCount() + (o.lineCount() == 1 ? " line" : " lines")
                + ", ordered " + o.orderDate() + ") is " + o.status().name().toLowerCase(Locale.ROOT).replace('_', ' ')
                + (o.expectedDeliveryDate() == null ? "" : "; delivery expected " + o.expectedDeliveryDate()) + ".";
        return new Reply("ANSWERED", text, List.of(new Source("PURCHASE_ORDER", o.id(), o.poNumber())));
    }

    private Reply supplier(DemoPrincipal principal, String reference) {
        Optional<SupplierView> found = reference == null ? Optional.empty() : supplierIn(principal, reference);
        if (found.isEmpty()) {
            return new Reply("NOT_FOUND", "I could not tell which supplier of this demo workspace you mean. Use its "
                    + "name or code as shown on the Suppliers page.", List.of());
        }
        SupplierView s = found.get();
        List<InvoiceViews.Summary> all = invoices.list(principal, null, null, s.id(), null, FIRST).getContent();
        Source supplier = new Source("SUPPLIER", s.id(), s.name());
        if (all.isEmpty()) {
            return new Reply("ANSWERED", s.name() + " (" + s.supplierCode() + ") has no invoices.", List.of(supplier));
        }
        Map<InvoiceStatus, Long> byStatus = all.stream().collect(Collectors.groupingBy(InvoiceViews.Summary::status,
                () -> new java.util.EnumMap<>(InvoiceStatus.class), Collectors.counting()));
        List<InvoiceViews.Summary> open = all.stream().filter(i -> OPEN.contains(i.status())).toList();
        List<Source> sources = new ArrayList<>(List.of(supplier));
        sources.addAll(sources(all));
        return new Reply("ANSWERED", s.name() + " (" + s.supplierCode() + ") has " + all.size()
                + (all.size() == 1 ? " invoice: " : " invoices: ")
                + byStatus.entrySet().stream().map(e -> e.getValue() + " " + status(e.getKey()))
                        .collect(Collectors.joining(", "))
                + ". Open amount: " + (open.isEmpty() ? "none" : totals(open)) + ".", limit(sources));
    }

    // --- wording ---

    private String described(InvoiceViews.Summary i) {
        return i.reference() + " from " + i.supplier().name() + " for " + i.currency() + " "
                + Money.formatAmount(i.totalAmount());
    }

    /** Per currency, never added across currencies: "EUR 2142.00; USD 540.00". */
    private static String totals(List<InvoiceViews.Summary> list) {
        Map<String, BigDecimal> sums = new TreeMap<>();
        list.forEach(i -> sums.merge(i.currency().name(), i.totalAmount(), BigDecimal::add));
        return sums.entrySet().stream().map(e -> e.getKey() + " " + Money.formatAmount(e.getValue()))
                .collect(Collectors.joining("; "));
    }

    private static String status(InvoiceStatus status) {
        return switch (status) {
            case DRAFT -> "draft";
            case PENDING_APPROVAL -> "waiting for approval";
            case APPROVED -> "approved";
            case REJECTED -> "rejected";
            case PAYMENT_READY -> "payment-ready";
        };
    }

    private static String matchStatus(String status) {
        return switch (status) {
            case "NOT_RUN" -> "not run yet";
            case "MATCHED" -> "matched";
            case "EXCEPTION" -> "exceptions found";
            case "OUTDATED" -> "outdated, the data changed after the last run";
            default -> status.toLowerCase(Locale.ROOT);
        };
    }

    /** "a, b and 3 more". */
    private static String listed(List<String> parts) {
        if (parts.size() <= MAX_LISTED) {
            return String.join("; ", parts);
        }
        return String.join("; ", parts.subList(0, MAX_LISTED)) + " and " + (parts.size() - MAX_LISTED) + " more";
    }

    private static Source source(InvoiceViews.Summary i) {
        return new Source("INVOICE", i.id(), i.reference());
    }

    private static List<Source> sources(List<InvoiceViews.Summary> list) {
        return limit(list.stream().map(AssistantAnswers::source).toList());
    }

    private static List<Source> limit(List<Source> sources) {
        Map<UUID, Source> unique = new LinkedHashMap<>();
        sources.forEach(s -> unique.putIfAbsent(s.entityId(), s));
        return unique.values().stream().limit(MAX_LISTED + 1L).toList();
    }
}
