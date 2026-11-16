package com.finpilot.audit.application;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Read side of the audit log: the history of one record, workspace-scoped (the caller passes the workspace from the
 * session). Entries are returned oldest first and contain only what was written: actor snapshot, action, summary and
 * the allow-listed field changes — never document contents or secrets.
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

    public List<Entry> forEntity(UUID workspaceId, String entityType, UUID entityId) {
        return jdbc.sql("""
                SELECT occurred_at, action, summary, actor_display_name, actor_roles, changes::text AS changes
                  FROM audit_logs
                 WHERE workspace_id = :workspaceId AND entity_type = :entityType AND entity_id = :entityId
                 ORDER BY occurred_at, id
                """)
                .param("workspaceId", workspaceId)
                .param("entityType", entityType)
                .param("entityId", entityId)
                .query((rs, n) -> new Entry(rs.getTimestamp("occurred_at").toInstant(), rs.getString("action"),
                        rs.getString("summary"), rs.getString("actor_display_name"), rs.getString("actor_roles"),
                        changes(rs.getString("changes"))))
                .list();
    }

    private Map<String, AuditEvent.Change> changes(String text) {
        return text == null ? Map.of() : json.readValue(text, CHANGES);
    }

    public record Entry(Instant occurredAt, String action, String summary, String actorDisplayName,
            String actorRoles, Map<String, AuditEvent.Change> changes) {
    }
}
