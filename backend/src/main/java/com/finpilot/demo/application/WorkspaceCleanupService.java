package com.finpilot.demo.application;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.config.DemoProperties;

/**
 * Expires and deletes demo workspaces (docs/security-design.md §8). One run, in one transaction:
 * <ol>
 *   <li>take a PostgreSQL <b>transaction-scoped advisory lock</b> — if another run (another instance, or an overlapping
 *       schedule) holds it, this run skips; the lock is released automatically at commit/rollback;</li>
 *   <li>mark ACTIVE workspaces past {@code expires_at} as EXPIRED and revoke their sessions;</li>
 *   <li>delete EXPIRED workspaces older than the grace period, in a bounded batch — foreign keys cascade to every
 *       workspace-owned row (identities, sessions, audit, sequences, idempotency keys, and later all finance data);</li>
 *   <li>delete idempotency keys older than 24 hours and AI usage records older than 90 days.</li>
 * </ol>
 * Only counts are logged — never ids or tokens. Deleted workspaces are announced with a
 * {@link WorkspacesDeletedEvent}; listeners remove data outside the database (uploaded documents) <em>after</em> the
 * commit, so a rolled-back run never loses files whose rows survive.
 */
@Service
public class WorkspaceCleanupService {

    /** Arbitrary but fixed application-wide key for the advisory lock (ASCII "FPCLEAN"). */
    public static final long ADVISORY_LOCK_KEY = 0x4650_434C_4541_4EL;
    static final int DELETE_BATCH_SIZE = 200;
    private static final java.time.Duration IDEMPOTENCY_RETENTION = java.time.Duration.ofHours(24);
    /** Usage survives its workspace for quotas and cost review, but not for ever (D-K1). */
    private static final java.time.Duration AI_USAGE_RETENTION = java.time.Duration.ofDays(90);

    private static final Logger log = LoggerFactory.getLogger(WorkspaceCleanupService.class);

    private final JdbcClient jdbc;
    private final DemoProperties properties;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public WorkspaceCleanupService(JdbcClient jdbc, DemoProperties properties, Clock clock,
            ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.clock = clock;
        this.events = events;
    }

    @Transactional
    public CleanupResult cleanUp() {
        Boolean locked = jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)")
                .param("key", ADVISORY_LOCK_KEY)
                .query(Boolean.class)
                .single();
        if (!Boolean.TRUE.equals(locked)) {
            log.info("demo.cleanup.skipped reason=another run holds the lock");
            return CleanupResult.SKIPPED;
        }

        Instant now = clock.instant();
        Timestamp nowTs = Timestamp.from(now);

        List<UUID> expired = jdbc.sql("""
                UPDATE demo_workspaces SET status = 'EXPIRED'
                 WHERE status = 'ACTIVE' AND expires_at <= :now
                RETURNING id""")
                .param("now", nowTs)
                .query(UUID.class)
                .list();
        int revoked = expired.isEmpty() ? 0 : jdbc.sql("""
                UPDATE demo_sessions SET revoked_at = :now, revoke_reason = 'WORKSPACE_EXPIRED'
                 WHERE workspace_id IN (:ids) AND revoked_at IS NULL""")
                .param("now", nowTs)
                .param("ids", expired)
                .update();

        List<UUID> deletedIds = jdbc.sql("""
                DELETE FROM demo_workspaces
                 WHERE id IN (SELECT id FROM demo_workspaces
                               WHERE status = 'EXPIRED' AND expires_at <= :cutoff
                               ORDER BY expires_at
                               LIMIT :batch)
                RETURNING id""")
                .param("cutoff", Timestamp.from(now.minus(properties.cleanupGracePeriod())))
                .param("batch", DELETE_BATCH_SIZE)
                .query(UUID.class)
                .list();
        int deleted = deletedIds.size();
        if (!deletedIds.isEmpty()) {
            events.publishEvent(new WorkspacesDeletedEvent(deletedIds));
        }

        int idempotencyKeys = jdbc.sql("DELETE FROM idempotency_keys WHERE created_at <= :cutoff")
                .param("cutoff", Timestamp.from(now.minus(IDEMPOTENCY_RETENTION)))
                .update();

        int aiUsage = jdbc.sql("DELETE FROM ai_usage_records WHERE created_at <= :cutoff")
                .param("cutoff", Timestamp.from(now.minus(AI_USAGE_RETENTION)))
                .update();

        CleanupResult result = new CleanupResult(true, expired.size(), revoked, deleted, idempotencyKeys, aiUsage);
        log.info("demo.cleanup.done expired={} sessionsRevoked={} workspacesDeleted={} idempotencyKeysDeleted={}"
                + " aiUsageRecordsDeleted={}",
                result.expired(), result.sessionsRevoked(), result.workspacesDeleted(),
                result.idempotencyKeysDeleted(), result.aiUsageRecordsDeleted());
        return result;
    }

    /** What one cleanup run did. {@code ran == false} means it was skipped because another run held the lock. */
    public record CleanupResult(boolean ran, int expired, int sessionsRevoked, int workspacesDeleted,
            int idempotencyKeysDeleted, int aiUsageRecordsDeleted) {

        static final CleanupResult SKIPPED = new CleanupResult(false, 0, 0, 0, 0, 0);
    }
}
