package com.finpilot.ai.domain;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Understands a question with fixed keyword rules: always available, no AI. Supplier names need the workspace's data,
 * so a question that matches nothing here may still be about a supplier (see {@code AssistantService}).
 */
public final class QuestionRules {

    public static final Pattern INVOICE_REFERENCE = Pattern.compile("\\bAP-?0*([0-9]{1,6})\\b", Pattern.CASE_INSENSITIVE);
    public static final Pattern PO_NUMBER = Pattern.compile("\\bPO-?0*([0-9]{1,6})\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern ACTION = Pattern.compile("^(?:please\\s+)?(?:(?:can|could|would|will)\\s+you\\s+)?"
            + "(?:approve|reject|pay|delete|discard|submit|cancel|close|issue|create|add|update|change|edit|send|email"
            + "|mark|run|match|revise|reset)\\b");
    private static final Pattern JUDGEMENT = Pattern.compile("\\b(?:should\\s+(?:i|we)|is\\s+it\\s+(?:safe|ok|okay)"
            + "|do\\s+you\\s+recommend|recommend|advise|advice|fraud\\w*|trust\\w*)\\b");
    private static final Pattern BLOCKED = Pattern.compile("\\b(?:block\\w*|exceptions?|discrepanc\\w*|mismatch\\w*"
            + "|stuck|problems?|issues?|can'?t\\s+be\\s+submitted|cannot\\s+be\\s+submitted|not\\s+match\\w*)\\b");
    private static final Pattern APPROVALS = Pattern.compile("\\b(?:approv\\w*|pending|awaiting|waiting|sign-?off)\\b");
    private static final Pattern DUE = Pattern.compile("\\b(?:due|overdue|late|deadlines?|payment\\s+dates?)\\b");

    private QuestionRules() {
    }

    public record Interpretation(AssistantIntent intent, String reference) {
    }

    public static Interpretation interpret(String question) {
        String q = question.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        if (ACTION.matcher(q).find() || JUDGEMENT.matcher(q).find()) {
            return new Interpretation(AssistantIntent.UNSUPPORTED_REQUEST, null);
        }
        Optional<String> invoice = invoiceReference(q);
        if (invoice.isPresent()) {
            return new Interpretation(AssistantIntent.INVOICE_STATUS, invoice.get());
        }
        Optional<String> order = poNumber(q);
        if (order.isPresent()) {
            return new Interpretation(AssistantIntent.PURCHASE_ORDER_STATUS, order.get());
        }
        if (BLOCKED.matcher(q).find()) {
            return new Interpretation(AssistantIntent.BLOCKED_INVOICES, null);
        }
        if (APPROVALS.matcher(q).find()) {
            return new Interpretation(AssistantIntent.PENDING_APPROVALS, null);
        }
        if (DUE.matcher(q).find()) {
            return new Interpretation(AssistantIntent.DUE_SOON, null);
        }
        return new Interpretation(AssistantIntent.OUT_OF_SCOPE, null);
    }

    /** "ap-2", "AP000002" and "AP-000002" all mean AP-000002. */
    public static Optional<String> invoiceReference(String text) {
        return normalised(INVOICE_REFERENCE.matcher(text), "AP-");
    }

    public static Optional<String> poNumber(String text) {
        return normalised(PO_NUMBER.matcher(text), "PO-");
    }

    private static Optional<String> normalised(Matcher matcher, String prefix) {
        return matcher.find() ? Optional.of(prefix + "%06d".formatted(Integer.parseInt(matcher.group(1))))
                : Optional.empty();
    }
}
