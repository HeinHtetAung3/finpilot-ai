-- V1: foundation for per-visitor demo isolation (BR-01, ADR-002).
-- Every workspace-owned table added later will reference demo_workspaces(id).
-- Status values are the minimal Phase 1 set; the lifecycle is finalised in Phase 3 (demo environment).

CREATE TABLE demo_workspaces (
    id           uuid        NOT NULL,
    seed_version integer     NOT NULL,
    status       varchar(20) NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),
    expires_at   timestamptz NOT NULL,

    CONSTRAINT pk_demo_workspaces PRIMARY KEY (id),
    CONSTRAINT ck_demo_workspaces_seed_version CHECK (seed_version > 0),
    CONSTRAINT ck_demo_workspaces_status CHECK (status IN ('ACTIVE', 'EXPIRED')),
    CONSTRAINT ck_demo_workspaces_expiry_after_creation CHECK (expires_at > created_at)
);

-- Supports the cleanup job: "find ACTIVE workspaces whose expires_at has passed".
CREATE INDEX ix_demo_workspaces_status_expires_at ON demo_workspaces (status, expires_at);

COMMENT ON TABLE demo_workspaces IS 'Isolated synthetic-data workspace per demo visitor';
COMMENT ON COLUMN demo_workspaces.seed_version IS 'Version of the synthetic seed data set used to populate the workspace';
