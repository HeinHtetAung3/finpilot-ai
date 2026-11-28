package com.finpilot.ai.application;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.ai.provider.ExtractionProvider.Usage;
import com.finpilot.config.AiProperties;

/**
 * Quotas and the global daily budget (security-design §13). A call is <em>reserved</em> before it is made, under an
 * application-wide transaction lock, with its worst-case cost; so any number of parallel requests together stay within
 * the limits. Usage survives its workspace: a reset or a new demo does not refund the day's budget.
 */
@Component
public class AiUsage {

    /** Arbitrary fixed advisory-lock key (ASCII "FPAIQUO"). */
    static final long ADVISORY_LOCK_KEY = 0x4650_4149_5155_4FL;

    private final JdbcClient jdbc;
    private final AiProperties properties;
    private final Clock clock;

    public AiUsage(JdbcClient jdbc, AiProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.clock = clock;
    }

    /** Result of a reservation; {@code rejected} names the exhausted limit, or is null. */
    public record Reservation(UUID id, Limit rejected) {
    }

    public enum Limit {
        WORKSPACE, DAY, BUDGET
    }

    /** Each operation has its own quotas; the daily budget is shared. */
    public enum Operation {
        EXTRACTION, EXPLANATION, ASSISTANT
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Reservation reserve(Operation operation, UUID workspaceId, String provider, String model,
            BigDecimal maxCost) {
        jdbc.sql("SELECT pg_advisory_xact_lock(:key)").param("key", ADVISORY_LOCK_KEY).query((rs, n) -> 1).single();
        Instant now = clock.instant();
        Timestamp dayStart = Timestamp.from(now.atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(ZoneOffset.UTC)
                .toInstant());

        Limit rejected = null;
        if (usedByWorkspace(operation, workspaceId) >= workspaceLimit(operation)) {
            rejected = Limit.WORKSPACE;
        }
        else if (jdbc.sql("SELECT count(*) FROM ai_usage_records WHERE created_at >= :dayStart"
                + " AND operation = :operation AND outcome <> 'REJECTED_QUOTA'")
                .param("dayStart", dayStart).param("operation", operation.name())
                .query(Long.class).single() >= dayLimit(operation)) {
            rejected = Limit.DAY;
        }
        else if (jdbc.sql("SELECT COALESCE(sum(estimated_cost_usd), 0) FROM ai_usage_records"
                + " WHERE created_at >= :dayStart")
                .param("dayStart", dayStart).query(BigDecimal.class).single().add(maxCost)
                .compareTo(properties.dailyBudgetUsd()) > 0) {
            rejected = Limit.BUDGET;
        }

        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO ai_usage_records (id, workspace_id, operation, provider, model, estimated_cost_usd, outcome,
                                              created_at)
                VALUES (:id, :workspaceId, :operation, :provider, :model, :cost, :outcome, :createdAt)
                """)
                .param("id", id)
                .param("workspaceId", workspaceId)
                .param("operation", operation.name())
                .param("provider", provider)
                .param("model", model)
                .param("cost", rejected == null ? maxCost : BigDecimal.ZERO)
                .param("outcome", rejected == null ? "STARTED" : "REJECTED_QUOTA")
                .param("createdAt", Timestamp.from(now))
                .update();
        return new Reservation(id, rejected);
    }

    /** Replaces the reservation with what the call really used. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void complete(UUID id, String outcome, Usage usage, long latencyMs) {
        jdbc.sql("""
                UPDATE ai_usage_records
                   SET outcome = :outcome, input_tokens = :input, output_tokens = :output, estimated_cost_usd = :cost,
                       latency_ms = :latency
                 WHERE id = :id AND outcome = 'STARTED'
                """)
                .param("outcome", outcome)
                .param("input", usage.inputTokens())
                .param("output", usage.outputTokens())
                .param("cost", usage.costUsd())
                .param("latency", (int) Math.min(latencyMs, Integer.MAX_VALUE))
                .param("id", id)
                .update();
    }

    /** The call ended without telling what it used and may still be billed: the reserved worst case stays counted. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void endedWithUnknownUsage(UUID id, String outcome, long latencyMs) {
        jdbc.sql("UPDATE ai_usage_records SET outcome = :outcome, latency_ms = :latency"
                + " WHERE id = :id AND outcome = 'STARTED'")
                .param("outcome", outcome)
                .param("latency", (int) Math.min(latencyMs, Integer.MAX_VALUE))
                .param("id", id)
                .update();
    }

    /** Readings this workspace may still start (display only; the reservation enforces it). */
    @Transactional(readOnly = true)
    public int remainingExtractions(UUID workspaceId) {
        return remaining(Operation.EXTRACTION, workspaceId);
    }

    /** Calls of {@code operation} this workspace may still make (display only; the reservation enforces it). */
    @Transactional(readOnly = true)
    public int remaining(Operation operation, UUID workspaceId) {
        return (int) Math.max(0, workspaceLimit(operation) - usedByWorkspace(operation, workspaceId));
    }

    /** The per-workspace limit of {@code operation}. */
    public int workspaceLimit(Operation operation) {
        return switch (operation) {
            case EXTRACTION -> properties.maxExtractionsPerWorkspace();
            case EXPLANATION -> properties.maxExplanationsPerWorkspace();
            case ASSISTANT -> properties.maxAssistantQuestionsPerWorkspace();
        };
    }

    private int dayLimit(Operation operation) {
        return switch (operation) {
            case EXTRACTION -> properties.maxExtractionsPerDay();
            case EXPLANATION -> properties.maxExplanationsPerDay();
            case ASSISTANT -> properties.maxAssistantQuestionsPerDay();
        };
    }

    private long usedByWorkspace(Operation operation, UUID workspaceId) {
        return jdbc.sql("SELECT count(*) FROM ai_usage_records WHERE workspace_id = :workspaceId"
                + " AND operation = :operation AND outcome <> 'REJECTED_QUOTA'")
                .param("workspaceId", workspaceId).param("operation", operation.name()).query(Long.class).single();
    }
}
