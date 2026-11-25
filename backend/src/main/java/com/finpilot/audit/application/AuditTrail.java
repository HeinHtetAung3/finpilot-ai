package com.finpilot.audit.application;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Read side of the audit log, workspace-scoped (the caller passes the workspace from the session): the history of one
 * record, and the whole workspace's history with filters. Entries contain only what was written: actor snapshot,
 * action, summary and the allow-listed field changes — never document contents or secrets.
 */
@Service
@Transactional(readOnly = true)
public class AuditTrail {

    private static final TypeReference<LinkedHashMap<String, AuditEvent.Change>> CHANGES = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public AuditTrail(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** One record's history, oldest first. */
    public List<Entry> forEntity(UUID workspaceId, String entityType, UUID entityId) {
        return jdbc.sql("""
                SELECT occurred_at, action, summary, actor_display_name, actor_roles, changes::text AS changes
                  FROM audit_logs
                 WHERE workspace_id = :workspaceId AND entity_type = :entityType AND entity_id = :entityId
                 ORDER BY occurred_at, seq
                """)
                .param("workspaceId", workspaceId)
                .param("entityType", entityType)
                .param("entityId", entityId)
                .query((rs, n) -> entry(rs))
                .list();
    }

    /**
     * The workspace's history, newest first. The WHERE clause is assembled from fixed fragments only; every value is a
     * bound parameter, and the workspace condition is always first.
     */
    public Page<Event> search(UUID workspaceId, Filter filter, Pageable pageable) {
        StringBuilder where = new StringBuilder(" WHERE workspace_id = :workspaceId");
        Map<String, Object> params = new HashMap<>();
        params.put("workspaceId", workspaceId);
        add(where, params, "entity_type = :entityType", "entityType", filter.entityType());
        add(where, params, "entity_id = :entityId", "entityId", filter.entityId());
        add(where, params, "action = :action", "action", filter.action());
        add(where, params, "actor_id = :actorId", "actorId", filter.actorId());
        add(where, params, "occurred_at >= :from", "from",
                filter.from() == null ? null : Timestamp.from(filter.from()));
        add(where, params, "occurred_at < :to", "to", filter.to() == null ? null : Timestamp.from(filter.to()));

        long total = jdbc.sql("SELECT count(*) FROM audit_logs" + where).params(params).query(Long.class).single();
        List<Event> events = jdbc.sql("""
                SELECT id, occurred_at, action, summary, actor_id, actor_display_name, actor_roles, entity_type,
                       entity_id, entity_label, changes::text AS changes
                  FROM audit_logs""" + where + " ORDER BY occurred_at DESC, seq DESC LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query((rs, n) -> new Event(rs.getObject("id", UUID.class), rs.getObject("actor_id", UUID.class),
                        rs.getString("entity_type"), rs.getObject("entity_id", UUID.class),
                        rs.getString("entity_label"), entry(rs)))
                .list();
        return new PageImpl<>(events, pageable, total);
    }

    private static void add(StringBuilder where, Map<String, Object> params, String condition, String name,
            Object value) {
        if (value != null) {
            where.append(" AND ").append(condition);
            params.put(name, value);
        }
    }

    private Entry entry(ResultSet rs) throws SQLException {
        return new Entry(rs.getTimestamp("occurred_at").toInstant(), rs.getString("action"), rs.getString("summary"),
                rs.getString("actor_display_name"), rs.getString("actor_roles"), changes(rs.getString("changes")));
    }

    private Map<String, AuditEvent.Change> changes(String text) {
        return text == null ? Map.of() : json.readValue(text, CHANGES);
    }

    /** Every condition is optional ({@code null} = any); {@code from} inclusive, {@code to} exclusive. */
    public record Filter(String entityType, UUID entityId, String action, UUID actorId, Instant from, Instant to) {
    }

    /** {@code actorId} is null for SYSTEM. */
    public record Event(UUID id, UUID actorId, String entityType, UUID entityId, String entityLabel, Entry entry) {
    }

    public record Entry(Instant occurredAt, String action, String summary, String actorDisplayName,
            String actorRoles, Map<String, AuditEvent.Change> changes) {
    }
}
