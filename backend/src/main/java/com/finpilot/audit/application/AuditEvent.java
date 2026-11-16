package com.finpilot.audit.application;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * One business event to record. {@code changes} must contain only allow-listed, non-sensitive fields: never
 * tokens, CSRF values, document contents or prompts (BR-10).
 *
 * @param action      UPPER_SNAKE verb phrase, e.g. {@code SUPPLIER_CREATED}
 * @param entityType  UPPER_SNAKE noun, e.g. {@code SUPPLIER}
 * @param entityLabel human-readable reference, e.g. {@code PO-000001}
 * @param summary     one readable sentence shown in the timeline
 */
public record AuditEvent(String action, String entityType, UUID entityId, String entityLabel, String summary,
        Map<String, Change> changes) {

    public AuditEvent {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(entityType, "entityType");
        Objects.requireNonNull(summary, "summary");
        changes = changes == null ? Map.of() : Map.copyOf(changes);
    }

    public static Builder of(String action, String entityType) {
        return new Builder(action, entityType);
    }

    /** Before/after value of one field. Values are rendered as strings (money stays exact). */
    public record Change(String from, String to) {
    }

    public static final class Builder {
        private final String action;
        private final String entityType;
        private UUID entityId;
        private String entityLabel;
        private String summary;
        private final Map<String, Change> changes = new LinkedHashMap<>();

        private Builder(String action, String entityType) {
            this.action = action;
            this.entityType = entityType;
        }

        public Builder entity(UUID id, String label) {
            this.entityId = id;
            this.entityLabel = label;
            return this;
        }

        public Builder summary(String summary) {
            this.summary = summary;
            return this;
        }

        public Builder change(String field, Object from, Object to) {
            changes.put(field, new Change(from == null ? null : from.toString(), to == null ? null : to.toString()));
            return this;
        }

        public AuditEvent build() {
            return new AuditEvent(action, entityType, entityId, entityLabel, summary, changes);
        }
    }
}
