package com.finpilot.ai.application;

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

import com.finpilot.ai.domain.Explanation;
import com.finpilot.ai.domain.ExplanationGrounding;
import com.finpilot.ai.domain.ExplanationWriter;
import com.finpilot.ai.provider.ExplanationProvider;
import com.finpilot.ai.provider.ExtractionProvider.ProviderException;
import com.finpilot.ai.provider.ExtractionProvider.Usage;
import com.finpilot.audit.application.AuditActor;
import com.finpilot.audit.application.AuditEvent;
import com.finpilot.audit.application.AuditService;
import com.finpilot.matching.application.MatchingService;
import com.finpilot.matching.application.MatchingViews;
import com.finpilot.security.DemoPrincipal;

/**
 * Explains a stored matching run in plain language (docs/api-design.md §3.11). Read-only: it never changes a run, an
 * exception, a status or a value.
 *
 * <p>The deterministic wording is always available. If an AI provider is configured it may reword it; its text is used
 * only when {@link ExplanationGrounding} accepts it. Quota, budget, time limit, an outage or an invented number all end
 * with the deterministic wording, never with an error.
 */
@Service
public class ExplanationService {

    private static final Logger log = LoggerFactory.getLogger(ExplanationService.class);

    private final Optional<ExplanationProvider> provider;
    private final MatchingService matching;
    private final AiCalls calls;
    private final AiUsage usage;
    private final AuditService audit;
    private final TransactionTemplate tx;

    public ExplanationService(ObjectProvider<ExplanationProvider> provider, MatchingService matching, AiCalls calls,
            AiUsage usage, AuditService audit, TransactionTemplate tx) {
        this.provider = Optional.ofNullable(provider.getIfAvailable());
        this.matching = matching;
        this.calls = calls;
        this.usage = usage;
        this.audit = audit;
        this.tx = tx;
    }

    public View explain(DemoPrincipal principal, UUID runId) {
        MatchingViews.Detail run = matching.get(principal, runId); // 404 for unknown ids and other workspaces
        Explanation facts = ExplanationWriter.explain(run);
        Worded worded = provider.isEmpty() || facts.items().isEmpty() ? new Worded(facts, null, null)
                : reworded(principal, provider.get(), facts);
        tx.executeWithoutResult(status -> audit.record(AuditActor.of(principal),
                AuditEvent.of("DISCREPANCIES_EXPLAINED", "INVOICE")
                        .entity(run.invoiceId(), run.invoiceReference())
                        .summary("Matching run " + run.runNumber() + " of " + run.invoiceReference() + " explained ("
                                + (worded.model() == null ? "fixed wording, no AI" : "AI wording, " + worded.model()) + ")")
                        .build()));
        return new View(run.id(), worded.model() == null ? "RULES" : "AI", worded.model(), worded.fallback(),
                worded.explanation());
    }

    private Worded reworded(DemoPrincipal principal, ExplanationProvider writer, Explanation facts) {
        if (!calls.tryAcquire()) {
            return new Worded(facts, null, "BUSY");
        }
        try {
            AiUsage.Reservation reservation = tx.execute(status -> usage.reserve(AiUsage.Operation.EXPLANATION,
                    principal.workspaceId(), writer.name(), writer.model(), writer.maxCostUsd()));
            if (reservation.rejected() != null) {
                return new Worded(facts, null, "QUOTA");
            }
            return call(writer, facts, reservation.id());
        }
        finally {
            calls.release();
        }
    }

    private Worded call(ExplanationProvider writer, Explanation facts, UUID usageId) {
        long start = System.nanoTime();
        try {
            ExplanationProvider.Answer answer = calls.run(() -> Objects.requireNonNull(writer.reword(facts)));
            complete(usageId, "SUCCEEDED", answer.usage(), start);
            return ExplanationGrounding.accept(facts, answer.summary(), answer.items())
                    .map(explanation -> new Worded(explanation, writer.model(), null))
                    .orElseGet(() -> {
                        log.warn("ai.explanation.not-grounded provider={}", writer.name());
                        return new Worded(facts, null, "NOT_GROUNDED");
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
                // Only the type: a provider's message could repeat what was sent.
                log.warn("ai.explanation.failed provider={} cause={}", writer.name(),
                        ex.getCause().getClass().getName());
                complete(usageId, "FAILED", null, start);
            }
        }
        return new Worded(facts, null, "UNAVAILABLE");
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

    private record Worded(Explanation explanation, String model, String fallback) {
    }

    /**
     * @param source   {@code RULES} (fixed wording) or {@code AI} (reworded, checked against the same facts)
     * @param fallback why the AI wording was not used, or null
     */
    public record View(UUID matchingRunId, String source, String model, String fallback, Explanation explanation) {
    }
}
