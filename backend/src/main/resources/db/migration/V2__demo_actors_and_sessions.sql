-- V2: demo identities and sessions (Phase 2, slice 1). See docs/database-design.md §3.2–3.3
-- and docs/security-design.md §2–3.
--
-- Isolation pattern used from here on: parents expose UNIQUE (workspace_id, id) and children reference
-- (workspace_id, parent_id), so PostgreSQL itself rejects links between different workspaces.
-- Intra-workspace FKs use the default NO ACTION (checked at end of statement), so a workspace delete can
-- cascade through all tables in one statement.

-- 1) Identities inside a workspace. demo_workspaces.id is the tenant root; children reference it
--    directly with ON DELETE CASCADE.
CREATE TABLE demo_actors (
    id           uuid        NOT NULL,
    workspace_id uuid        NOT NULL,
    actor_key    varchar(30) NOT NULL,
    display_name varchar(80) NOT NULL,
    title        varchar(80) NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT pk_demo_actors PRIMARY KEY (id),
    CONSTRAINT fk_demo_actors_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_demo_actors_workspace_id UNIQUE (workspace_id, id),
    CONSTRAINT uk_demo_actors_workspace_actor_key UNIQUE (workspace_id, actor_key),
    CONSTRAINT ck_demo_actors_actor_key CHECK (actor_key IN ('CLERK', 'APPROVER', 'MANAGER'))
);

-- 2) Roles per identity (an actor may hold several, e.g. the Finance Manager holds both).
CREATE TABLE demo_actor_roles (
    actor_id     uuid        NOT NULL,
    role         varchar(20) NOT NULL,
    workspace_id uuid        NOT NULL,

    CONSTRAINT pk_demo_actor_roles PRIMARY KEY (actor_id, role),
    CONSTRAINT fk_demo_actor_roles_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT fk_demo_actor_roles_actor
        FOREIGN KEY (workspace_id, actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT ck_demo_actor_roles_role CHECK (role IN ('AP_CLERK', 'APPROVER'))
);

CREATE INDEX ix_demo_actor_roles_workspace_actor ON demo_actor_roles (workspace_id, actor_id);

-- 3) Sessions. Only the SHA-256 hash of the opaque token is stored — never the token itself.
CREATE TABLE demo_sessions (
    id                  uuid        NOT NULL,
    workspace_id        uuid        NOT NULL,
    active_actor_id     uuid        NOT NULL,
    token_hash          bytea       NOT NULL,
    created_at          timestamptz NOT NULL,
    last_seen_at        timestamptz NOT NULL,
    absolute_expires_at timestamptz NOT NULL,
    revoked_at          timestamptz NULL,
    revoke_reason       varchar(30) NULL,

    CONSTRAINT pk_demo_sessions PRIMARY KEY (id),
    CONSTRAINT fk_demo_sessions_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    -- The active identity must belong to the session's workspace (composite FK).
    CONSTRAINT fk_demo_sessions_active_actor
        FOREIGN KEY (workspace_id, active_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT uk_demo_sessions_token_hash UNIQUE (token_hash),
    CONSTRAINT ck_demo_sessions_token_hash_length CHECK (octet_length(token_hash) = 32),
    CONSTRAINT ck_demo_sessions_expiry CHECK (absolute_expires_at > created_at),
    CONSTRAINT ck_demo_sessions_revoke_reason
        CHECK (revoke_reason IN ('ENDED_BY_USER', 'REPLACED', 'WORKSPACE_EXPIRED')),
    CONSTRAINT ck_demo_sessions_revocation_consistent
        CHECK ((revoked_at IS NULL) = (revoke_reason IS NULL))
);

CREATE INDEX ix_demo_sessions_workspace_actor ON demo_sessions (workspace_id, active_actor_id);
-- Supports the expiry cleanup job (slice 5).
CREATE INDEX ix_demo_sessions_active_expiry ON demo_sessions (absolute_expires_at) WHERE revoked_at IS NULL;

COMMENT ON COLUMN demo_sessions.token_hash IS 'SHA-256 of the opaque session token; the token itself is never stored';
