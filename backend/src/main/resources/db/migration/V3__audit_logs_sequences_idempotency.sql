-- V3: cross-cutting foundations (Phase 2, slice 2). See docs/database-design.md §3.4–3.6.

-- 1) Append-only business audit trail (BR-10). Written in the same transaction as the change it describes.
CREATE TABLE audit_logs (
    id                 uuid         NOT NULL,
    workspace_id       uuid         NOT NULL,
    actor_id           uuid         NULL,          -- NULL = SYSTEM (seed, cleanup)
    actor_display_name varchar(80)  NOT NULL,      -- snapshot at the time of the event
    actor_roles        varchar(60)  NOT NULL,      -- snapshot, e.g. 'AP_CLERK,APPROVER' or 'SYSTEM'
    action             varchar(60)  NOT NULL,
    entity_type        varchar(40)  NOT NULL,
    entity_id          uuid         NULL,
    entity_label       varchar(80)  NULL,
    summary            varchar(300) NOT NULL,
    changes            jsonb        NULL,          -- allow-listed {"field": {"from": x, "to": y}} only
    request_id         uuid         NULL,          -- correlates with application logs
    occurred_at        timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT pk_audit_logs PRIMARY KEY (id),
    CONSTRAINT fk_audit_logs_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT fk_audit_logs_actor
        FOREIGN KEY (workspace_id, actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT ck_audit_logs_action CHECK (action ~ '^[A-Z][A-Z_]{2,59}$'),
    CONSTRAINT ck_audit_logs_entity_type CHECK (entity_type ~ '^[A-Z][A-Z_]{1,39}$'),
    CONSTRAINT ck_audit_logs_changes_object CHECK (changes IS NULL OR jsonb_typeof(changes) = 'object')
);

CREATE INDEX ix_audit_logs_workspace_time ON audit_logs (workspace_id, occurred_at DESC);
CREATE INDEX ix_audit_logs_workspace_entity ON audit_logs (workspace_id, entity_type, entity_id, occurred_at DESC);
CREATE INDEX ix_audit_logs_workspace_actor ON audit_logs (workspace_id, actor_id);

-- History cannot be rewritten: any UPDATE fails, even from application code with a bug.
-- Rows disappear only when their whole workspace is deleted (ON DELETE CASCADE).
CREATE FUNCTION audit_logs_reject_update() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'audit_logs is append-only: updates are not allowed'
        USING ERRCODE = 'restrict_violation';
END;
$$;

CREATE TRIGGER trg_audit_logs_append_only
    BEFORE UPDATE ON audit_logs
    FOR EACH ROW EXECUTE FUNCTION audit_logs_reject_update();

-- 2) Human-readable document numbers per workspace (PO-000001, GR-000001, AP-000001).
CREATE TABLE workspace_sequences (
    workspace_id  uuid        NOT NULL,
    sequence_name varchar(30) NOT NULL,
    next_value    bigint      NOT NULL,

    CONSTRAINT pk_workspace_sequences PRIMARY KEY (workspace_id, sequence_name),
    CONSTRAINT fk_workspace_sequences_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT ck_workspace_sequences_name
        CHECK (sequence_name IN ('PURCHASE_ORDER', 'GOODS_RECEIPT', 'INVOICE')),
    CONSTRAINT ck_workspace_sequences_next_value CHECK (next_value > 0)
);

-- 3) Idempotency keys: a retried create (e.g. a double-submitted goods receipt) replays the first response.
CREATE TABLE idempotency_keys (
    workspace_id    uuid        NOT NULL,
    idempotency_key varchar(64) NOT NULL,
    request_hash    bytea       NOT NULL,          -- SHA-256 of method + path + body
    response_status integer     NULL,
    response_body   jsonb       NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT pk_idempotency_keys PRIMARY KEY (workspace_id, idempotency_key),
    CONSTRAINT fk_idempotency_keys_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT ck_idempotency_keys_key CHECK (idempotency_key ~ '^[A-Za-z0-9_-]{8,64}$'),
    CONSTRAINT ck_idempotency_keys_request_hash CHECK (octet_length(request_hash) = 32)
);

-- Supports the 24-hour expiry cleanup (slice 5).
CREATE INDEX ix_idempotency_keys_created_at ON idempotency_keys (created_at);
