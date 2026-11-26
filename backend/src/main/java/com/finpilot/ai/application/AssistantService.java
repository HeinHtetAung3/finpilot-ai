package com.finpilot.ai.application;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.finpilot.ai.domain.AssistantIntent;
import com.finpilot.ai.domain.QuestionRules;
import com.finpilot.ai.domain.QuestionRules.Interpretation;
import com.finpilot.ai.provider.ExtractionProvider.ProviderException;
import com.finpilot.ai.provider.ExtractionProvider.Usage;
import com.finpilot.ai.provider.QuestionProvider;
import com.finpilot.audit.application.AuditActor;
import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditService;
import com.finpilot.security.DemoPrincipal;

/**
 * The read-only finance assistant (BR-14, security-design §13). Two steps that are kept apart:
 * <ol>
 *   <li><b>Understand</b> the question: keyword rules, or optionally a model that sees only the question and returns one
 *       of the fixed question types and a reference, validated here. Quota, budget, time limit, an outage or an invalid
 *       answer all fall back to the rules.</li>
 *   <li><b>Answer</b> it with code from the workspace-scoped read services ({@link AssistantAnswers}). No model sees
 *       workspace data or writes the answer, so it cannot leak records or invent figures.</li>
 * </ol>
 * Questions are not stored (decision D-L1); the audit keeps their length and type, not their text.
 */
@Service
public class AssistantService {

    public static final int MAX_QUESTION = 500;
    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);

    private final Optional<QuestionProvider> provider;
    private final AssistantAnswers answers;
    private final AiCalls calls;
    private final AiUsage usage;
    private final AuditService audit;
    private final TransactionTemplate tx;

    public AssistantService(ObjectProvider<QuestionProvider> provider, AssistantAnswers answers, AiCalls calls,
            AiUsage usage, AuditService audit, TransactionTemplate tx) {
        this.provider = Optional.ofNullable(provider.getIfAvailable());
        this.answers = answers;
        this.calls = calls;
        this.usage = usage;
        this.audit = audit;
        this.tx = tx;
    }

    public View ask(DemoPrincipal principal, String question) {
        Understood understood = provider.map(p -> understood(principal, p, question))
                .orElseGet(() -> byRules(principal, question, null));
        AssistantAnswers.Reply reply = answers.answer(principal, understood.intent(), understood.reference());
        tx.executeWithoutResult(status -> audit.record(AuditActor.of(principal),
                AuditEvent.of("ASSISTANT_QUESTION_ANSWERED", "DEMO_WORKSPACE")
                        .summary("Question of " + question.strip().length() + " characters: "
                                + understood.intent().name().toLowerCase(Locale.ROOT).replace('_', ' ') + ", "
                                + reply.outcome().toLowerCase(Locale.ROOT).replace('_', ' ') + " ("
                                + (understood.model() == null ? "rules, no AI" : "understood by " + understood.model())
                                + ")")
                        .build()));
        return new View(reply.outcome(), reply.answer(), reply.sources().stream()
                .map(s -> new Source(s.entityType(), s.entityId(), s.label())).toList(), understood.intent().name(),
                understood.model() == null ? "RULES" : "AI", understood.model(), understood.fallback());
    }

    /** Rules, plus supplier names, which need the workspace's data. */
    private Understood byRules(DemoPrincipal principal, String question, String fallback) {
        Interpretation rules = QuestionRules.interpret(question);
        if (rules.intent() == AssistantIntent.OUT_OF_SCOPE && answers.supplierIn(principal, question).isPresent()) {
            return new Understood(AssistantIntent.SUPPLIER_INVOICES, question, null, fallback);
        }
        return new Understood(rules.intent(), rules.reference(), null, fallback);
    }

    private Understood understood(DemoPrincipal principal, QuestionProvider reader, String question) {
        if (!calls.tryAcquire()) {
            return byRules(principal, question, "BUSY");
        }
        try {
            AiUsage.Reservation reservation = tx.execute(status -> usage.reserve(AiUsage.Operation.ASSISTANT,
                    principal.workspaceId(), reader.name(), reader.model(), reader.maxCostUsd()));
            if (reservation.rejected() != null) {
                return byRules(principal, question, "QUOTA");
            }
            return call(principal, reader, question, reservation.id());
        }
        finally {
            calls.release();
        }
    }

    private Understood call(DemoPrincipal principal, QuestionProvider reader, String question, UUID usageId) {
        long start = System.nanoTime();
        try {
            QuestionProvider.Answer answer = calls.run(() -> Objects.requireNonNull(reader.interpret(question)));
            complete(usageId, "SUCCEEDED", answer.usage(), start);
            return validated(answer, reader.model()).orElseGet(() -> {
                log.warn("ai.assistant.invalid-answer provider={}", reader.name());
                return byRules(principal, question, "NOT_UNDERSTOOD");
            });
        }
        catch (TimeoutException ex) {
            complete(usageId, "TIMED_OUT", null, start);
        }
        catch (InterruptedException ex) {
            complete(usageId, "TIMED_OUT", null, start);
            Thread.currentThread().interrupt();
        }
        catch (ExecutionException ex) {
            if (ex.getCause() instanceof ProviderException problem) {
                complete(usageId, "FAILED", problem.usage(), start);
            }
            else {
                // Only the type: a provider's message could repeat the question.
                log.warn("ai.assistant.failed provider={} cause={}", reader.name(), ex.getCause().getClass().getName());
                complete(usageId, "FAILED", null, start);
            }
        }
        return byRules(principal, question, "UNAVAILABLE");
    }

    /**
     * Only a known type, and only with a reference of the right form: an invoice reference, a PO number or a short
     * supplier text that is later matched against the workspace's own suppliers.
     */
    static Optional<Understood> validated(QuestionProvider.Answer answer, String model) {
        AssistantIntent intent;
        try {
            intent = AssistantIntent.valueOf(String.valueOf(answer.intent()));
        }
        catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
        String reference = answer.reference() == null ? "" : answer.reference().strip();
        Optional<String> checked = switch (intent) {
            case INVOICE_STATUS -> QuestionRules.invoiceReference(reference).filter(r -> reference.length() <= 12);
            case PURCHASE_ORDER_STATUS -> QuestionRules.poNumber(reference).filter(r -> reference.length() <= 12);
            case SUPPLIER_INVOICES -> Optional.of(reference)
                    .filter(r -> r.length() >= 2 && r.length() <= 120 && r.chars().noneMatch(Character::isISOControl));
            default -> Optional.of("");
        };
        return checked.map(r -> new Understood(intent, r.isEmpty() ? null : r, model, null));
    }

    private void complete(UUID usageId, String outcome, Usage used, long start) {
        long latencyMs = (System.nanoTime() - start) / 1_000_000;
        tx.executeWithoutResult(status -> {
            if (used == null) {
                usage.endedWithUnknownUsage(usageId, outcome, latencyMs);
            }
            else {
                usage.complete(usageId, outcome, used, latencyMs);
            }
        });
    }

    record Understood(AssistantIntent intent, String reference, String model, String fallback) {
    }

    public record Source(String entityType, UUID entityId, String label) {
    }

    /**
     * @param outcome       ANSWERED, NOT_FOUND or DECLINED
     * @param interpretedBy RULES or AI (only the understanding; the answer always comes from code)
     * @param fallback      why AI understanding was tried but not used, or null
     */
    public record View(String outcome, String answer, List<Source> sources, String intent, String interpretedBy,
            String model, String fallback) {
    }
}
