package com.finpilot.audit.application;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.orm.jpa.vendor.HibernateJpaDialect;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.finpilot.common.web.RequestIds;

import jakarta.persistence.EntityManager;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes append-only audit events (BR-10).
 *
 * <p>{@link Propagation#MANDATORY}: an audit row can only be written <em>inside</em> the business transaction it
 * describes. If the change rolls back, its audit row rolls back too; if the audit insert fails, the change fails.
 * Consistency is preferred over decoupling (no async events that could be lost).
 *
 * <p>The actor's display name and roles are snapshotted by the insert itself, so the trail stays readable even if
 * identities change later.
 */
@Service
public class AuditService {

    private static final String INSERT = """
            INSERT INTO audit_logs (id, workspace_id, actor_id, actor_display_name, actor_roles, action, entity_type,
                                    entity_id, entity_label, summary, changes, request_id, occurred_at)
            VALUES (:id, :workspaceId, :actorId,
                    COALESCE((SELECT display_name FROM demo_actors
                               WHERE workspace_id = :workspaceId AND id = :actorId), 'SYSTEM'),
                    :roles, :action, :entityType, :entityId, :entityLabel, :summary,
                    CAST(:changes AS jsonb), :requestId, :occurredAt)
            """;

    private static final HibernateJpaDialect HIBERNATE_TRANSLATOR = new HibernateJpaDialect();

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Clock clock;
    private final EntityManager entityManager;

    public AuditService(JdbcClient jdbc, JsonMapper json, Clock clock, EntityManager entityManager) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
        this.entityManager = entityManager;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID record(AuditActor actor, AuditEvent event) {
        // The insert below is plain SQL; write pending JPA changes of this transaction first so the foreign keys
        // and the actor-name snapshot see the current state (e.g. an identity created earlier in the same request).
        flushPendingChanges();
        UUID id = UUID.randomUUID();
        jdbc.sql(INSERT)
                .param("id", id)
                .param("workspaceId", actor.workspaceId())
                .param("actorId", actor.actorId())
                .param("roles", actor.rolesSnapshot())
                .param("action", event.action())
                .param("entityType", event.entityType())
                .param("entityId", event.entityId())
                .param("entityLabel", event.entityLabel())
                .param("summary", event.summary())
                .param("changes", event.changes().isEmpty() ? null : json.writeValueAsString(event.changes()))
                .param("requestId", RequestIds.currentUuid().orElse(null))
                .param("occurredAt", Timestamp.from(clock.instant()))
                .update();
        return id;
    }

    /** Number of audit events in a workspace (e.g. to summarise a workspace that is being reset). */
    public long countEvents(UUID workspaceId) {
        return jdbc.sql("SELECT count(*) FROM audit_logs WHERE workspace_id = :workspaceId")
                .param("workspaceId", workspaceId)
                .query(Long.class)
                .single();
    }

    /**
     * A direct {@code EntityManager} call bypasses Spring's repository exception translation, so a constraint
     * violation would surface as a raw Hibernate exception (HTTP 500). Translate it like a repository would, so it
     * becomes a {@link org.springframework.dao.DataIntegrityViolationException} (HTTP 409).
     */
    private void flushPendingChanges() {
        try {
            entityManager.flush();
        }
        catch (RuntimeException ex) {
            // Same translator Spring Data repositories use for Hibernate (the generic JPA helper would only produce
            // a JpaSystemException for Hibernate's own constraint exceptions).
            RuntimeException translated = HIBERNATE_TRANSLATOR.translateExceptionIfPossible(ex);
            throw translated != null ? translated : ex;
        }
    }
}
