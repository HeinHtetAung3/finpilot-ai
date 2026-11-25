package com.finpilot.ai.application;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.finpilot.ai.domain.ExtractionSchema;
import com.finpilot.ai.domain.FieldReview;

/** SQL of the extraction tables. Every statement is scoped by the workspace from the session. */
@Component
class ExtractionStore {

    private static final String SELECT_RUN = """
            SELECT r.id, r.extraction_document_id, r.invoice_id, r.provider, r.model, r.status, r.review_status,
                   r.error_code, r.safe_error_message, r.requested_by_actor_id, r.reviewed_by_actor_id, r.created_at,
                   r.completed_at, r.reviewed_at, d.storage_key, d.original_filename, d.media_type, d.size_bytes,
                   d.content_removed_at
              FROM ai_extraction_runs r
              JOIN ai_extraction_documents d ON d.workspace_id = r.workspace_id AND d.id = r.extraction_document_id
             WHERE r.workspace_id = :workspaceId
            """;

    private final JdbcClient jdbc;

    ExtractionStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void insertDocument(UUID workspaceId, UUID id, String storageKey, String filename, String mediaType, long size,
            byte[] sha256, UUID actorId, Instant now) {
        jdbc.sql("""
                INSERT INTO ai_extraction_documents (id, workspace_id, storage_key, original_filename, media_type,
                                                     size_bytes, sha256, uploaded_at, uploaded_by_actor_id)
                VALUES (:id, :workspaceId, :key, :filename, :mediaType, :size, :sha256, :now, :actorId)
                """)
                .param("id", id).param("workspaceId", workspaceId).param("key", storageKey)
                .param("filename", filename).param("mediaType", mediaType).param("size", size)
                .param("sha256", sha256).param("now", Timestamp.from(now)).param("actorId", actorId)
                .update();
    }

    void insertRun(UUID workspaceId, UUID id, UUID documentId, String provider, String model, UUID actorId,
            Instant now) {
        jdbc.sql("""
                INSERT INTO ai_extraction_runs (id, workspace_id, extraction_document_id, provider, model,
                                                schema_version, requested_by_actor_id, created_at)
                VALUES (:id, :workspaceId, :documentId, :provider, :model, :schemaVersion, :actorId, :now)
                """)
                .param("id", id).param("workspaceId", workspaceId).param("documentId", documentId)
                .param("provider", provider).param("model", model)
                .param("schemaVersion", ExtractionSchema.VERSION).param("actorId", actorId)
                .param("now", Timestamp.from(now))
                .update();
    }

    /** {@code false} when the run is no longer pending (e.g. given up as stale in the meantime). */
    boolean succeed(UUID workspaceId, UUID runId, List<ExtractionSchema.Field> fields, Instant now) {
        int updated = jdbc.sql("""
                UPDATE ai_extraction_runs
                   SET status = 'SUCCEEDED', structured_output = CAST(:output AS jsonb), completed_at = :now
                 WHERE workspace_id = :workspaceId AND id = :id AND status = 'PENDING'
                """)
                .param("output", ExtractionSchema.canonicalJson(fields)).param("now", Timestamp.from(now))
                .param("workspaceId", workspaceId).param("id", runId)
                .update();
        if (updated == 0) {
            return false;
        }
        for (ExtractionSchema.Field f : fields) {
            jdbc.sql("""
                    INSERT INTO ai_extracted_fields (id, workspace_id, extraction_run_id, field_path, extracted_value,
                                                     confidence)
                    VALUES (:id, :workspaceId, :runId, :path, :value, :confidence)
                    """)
                    .param("id", UUID.randomUUID()).param("workspaceId", workspaceId).param("runId", runId)
                    .param("path", f.path()).param("value", f.value()).param("confidence", f.confidence())
                    .update();
        }
        return true;
    }

    boolean fail(UUID workspaceId, UUID runId, String status, String code, String message, Instant now) {
        return jdbc.sql("""
                UPDATE ai_extraction_runs
                   SET status = :status, error_code = :code, safe_error_message = :message, completed_at = :now
                 WHERE workspace_id = :workspaceId AND id = :id AND status = 'PENDING'
                """)
                .param("status", status).param("code", code).param("message", message)
                .param("now", Timestamp.from(now)).param("workspaceId", workspaceId).param("id", runId)
                .update() > 0;
    }

    /** Runs whose call can no longer finish (the server stopped in between) end as TIMED_OUT instead of hanging. */
    void giveUpStale(UUID workspaceId, Duration olderThan, Instant now) {
        jdbc.sql("""
                UPDATE ai_extraction_runs
                   SET status = 'TIMED_OUT', error_code = 'INTERRUPTED',
                       safe_error_message = 'Reading was interrupted. Enter the invoice manually or try again.',
                       completed_at = :now
                 WHERE workspace_id = :workspaceId AND status = 'PENDING' AND created_at < :limit
                """)
                .param("now", Timestamp.from(now)).param("workspaceId", workspaceId)
                .param("limit", Timestamp.from(now.minus(olderThan)))
                .update();
    }

    Optional<Run> find(UUID workspaceId, UUID id) {
        return jdbc.sql(SELECT_RUN + " AND r.id = :id").param("workspaceId", workspaceId).param("id", id)
                .query((rs, n) -> run(rs)).optional();
    }

    /** Same, holding the run's row lock: two confirmations (or confirm and discard) cannot both win. */
    Optional<Run> findForUpdate(UUID workspaceId, UUID id) {
        return jdbc.sql(SELECT_RUN + " AND r.id = :id FOR UPDATE OF r")
                .param("workspaceId", workspaceId).param("id", id)
                .query((rs, n) -> run(rs)).optional();
    }

    Page<Run> list(UUID workspaceId, String reviewStatus, Pageable pageable) {
        String filter = reviewStatus == null ? "" : " AND r.review_status = :reviewStatus";
        var count = jdbc.sql("SELECT count(*) FROM ai_extraction_runs r WHERE r.workspace_id = :workspaceId" + filter)
                .param("workspaceId", workspaceId);
        var rows = jdbc.sql(SELECT_RUN + filter + " ORDER BY r.created_at DESC, r.id LIMIT :limit OFFSET :offset")
                .param("workspaceId", workspaceId).param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset());
        if (reviewStatus != null) {
            count = count.param("reviewStatus", reviewStatus);
            rows = rows.param("reviewStatus", reviewStatus);
        }
        return new PageImpl<>(rows.query((rs, n) -> run(rs)).list(), pageable, count.query(Long.class).single());
    }

    /** Fields by run, in the order of the schema (header first, then lines). */
    Map<UUID, List<StoredField>> fields(UUID workspaceId, Collection<UUID> runIds) {
        if (runIds.isEmpty()) {
            return Map.of();
        }
        return jdbc.sql("""
                SELECT id, extraction_run_id, field_path, extracted_value, confidence, review_state, corrected_value
                  FROM ai_extracted_fields
                 WHERE workspace_id = :workspaceId AND extraction_run_id IN (:runIds)
                """)
                .param("workspaceId", workspaceId).param("runIds", runIds)
                .query((rs, n) -> new StoredField(rs.getObject("id", UUID.class),
                        rs.getObject("extraction_run_id", UUID.class), rs.getString("field_path"),
                        rs.getString("extracted_value"), rs.getBigDecimal("confidence"),
                        rs.getString("review_state"), rs.getString("corrected_value")))
                .list().stream()
                .collect(Collectors.groupingBy(StoredField::runId));
    }

    void reviewField(UUID workspaceId, UUID fieldId, FieldReview.Outcome outcome) {
        jdbc.sql("""
                UPDATE ai_extracted_fields SET review_state = :state, corrected_value = :corrected
                 WHERE workspace_id = :workspaceId AND id = :id
                """)
                .param("state", outcome.state().name()).param("corrected", outcome.correctedValue())
                .param("workspaceId", workspaceId).param("id", fieldId)
                .update();
    }

    void reviewed(UUID workspaceId, UUID runId, String reviewStatus, UUID invoiceId, UUID actorId, Instant now) {
        jdbc.sql("""
                UPDATE ai_extraction_runs
                   SET review_status = :reviewStatus, invoice_id = :invoiceId, reviewed_by_actor_id = :actorId,
                       reviewed_at = :now
                 WHERE workspace_id = :workspaceId AND id = :id
                """)
                .param("reviewStatus", reviewStatus).param("invoiceId", invoiceId).param("actorId", actorId)
                .param("now", Timestamp.from(now)).param("workspaceId", workspaceId).param("id", runId)
                .update();
    }

    void contentRemoved(UUID workspaceId, UUID documentId, Instant now) {
        jdbc.sql("UPDATE ai_extraction_documents SET content_removed_at = :now"
                + " WHERE workspace_id = :workspaceId AND id = :id AND content_removed_at IS NULL")
                .param("now", Timestamp.from(now)).param("workspaceId", workspaceId).param("id", documentId)
                .update();
    }

    private static Run run(ResultSet rs) throws SQLException {
        return new Run(rs.getObject("id", UUID.class), rs.getObject("extraction_document_id", UUID.class),
                rs.getObject("invoice_id", UUID.class), rs.getString("provider"), rs.getString("model"),
                rs.getString("status"), rs.getString("review_status"), rs.getString("error_code"),
                rs.getString("safe_error_message"), rs.getObject("requested_by_actor_id", UUID.class),
                rs.getObject("reviewed_by_actor_id", UUID.class), instant(rs, "created_at"),
                instant(rs, "completed_at"), instant(rs, "reviewed_at"), rs.getString("storage_key"),
                rs.getString("original_filename"), rs.getString("media_type"), rs.getLong("size_bytes"),
                rs.getTimestamp("content_removed_at") == null);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    record Run(UUID id, UUID documentId, UUID invoiceId, String provider, String model, String status,
            String reviewStatus, String errorCode, String errorMessage, UUID requestedByActorId,
            UUID reviewedByActorId, Instant createdAt, Instant completedAt, Instant reviewedAt, String storageKey,
            String filename, String mediaType, long sizeBytes, boolean contentAvailable) {
    }

    record StoredField(UUID id, UUID runId, String path, String value, BigDecimal confidence, String reviewState,
            String correctedValue) {
    }
}
