package com.finpilot.common.sequence;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Per-workspace document numbers ({@code PO-000001}, {@code GR-000001}, {@code AP-000001}).
 *
 * <p>One atomic upsert: the first call creates the counter, later calls increment it under PostgreSQL's row lock,
 * so concurrent requests can never receive the same number. Numbers taken by a transaction that later rolls back
 * are skipped (gaps are acceptable; duplicates are not). Per-workspace counters also avoid leaking how many
 * documents other visitors created.
 */
@Service
public class WorkspaceSequenceService {

    private static final String NEXT = """
            INSERT INTO workspace_sequences (workspace_id, sequence_name, next_value)
            VALUES (:workspaceId, :name, 2)
            ON CONFLICT (workspace_id, sequence_name)
            DO UPDATE SET next_value = workspace_sequences.next_value + 1
            RETURNING next_value - 1
            """;

    private final JdbcClient jdbc;

    public WorkspaceSequenceService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Next number for {@code sequence} in the workspace; joins the caller's transaction if there is one. */
    @Transactional(propagation = Propagation.REQUIRED)
    public long next(UUID workspaceId, DocumentSequence sequence) {
        return jdbc.sql(NEXT)
                .param("workspaceId", workspaceId)
                .param("name", sequence.name())
                .query(Long.class)
                .single();
    }

    /** Next formatted document number, e.g. {@code PO-000042}. */
    public String nextNumber(UUID workspaceId, DocumentSequence sequence) {
        return sequence.format(next(workspaceId, sequence));
    }
}
