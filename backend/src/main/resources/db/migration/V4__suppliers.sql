-- V4: suppliers (Phase 4). See docs/database-design.md §3.7 and docs/business-workflows.md §3.1 (WF-01..WF-04).
-- Deviations from the design table, both for exact Hibernate validation without custom type mappings:
--   default_currency varchar(3) (not char(3), which pads) and payment_terms_days integer (not smallint).

CREATE TABLE suppliers (
    id                  uuid         NOT NULL,
    workspace_id        uuid         NOT NULL,
    supplier_code       varchar(20)  NOT NULL,
    name                varchar(200) NOT NULL,
    contact_name        varchar(120) NULL,
    contact_email       varchar(254) NULL,
    default_currency    varchar(3)   NOT NULL,
    payment_terms_days  integer      NOT NULL,
    status              varchar(20)  NOT NULL,
    deactivated_at      timestamptz  NULL,
    version             bigint       NOT NULL DEFAULT 0,
    created_at          timestamptz  NOT NULL,
    created_by_actor_id uuid         NULL,     -- NULL = SYSTEM (seed)
    updated_at          timestamptz  NOT NULL,
    updated_by_actor_id uuid         NULL,

    CONSTRAINT pk_suppliers PRIMARY KEY (id),
    CONSTRAINT fk_suppliers_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    -- Parents of future purchase orders and invoices reference (workspace_id, id): no cross-workspace links.
    CONSTRAINT uk_suppliers_workspace_id UNIQUE (workspace_id, id),
    -- WF-01: a supplier code is unique within a workspace (other workspaces may reuse it).
    CONSTRAINT uk_suppliers_workspace_code UNIQUE (workspace_id, supplier_code),
    CONSTRAINT fk_suppliers_created_by
        FOREIGN KEY (workspace_id, created_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT fk_suppliers_updated_by
        FOREIGN KEY (workspace_id, updated_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT ck_suppliers_code CHECK (supplier_code ~ '^[A-Z0-9-]{3,20}$'),
    CONSTRAINT ck_suppliers_name CHECK (name = btrim(name) AND char_length(name) >= 2),
    CONSTRAINT ck_suppliers_contact_email CHECK (contact_email IS NULL OR contact_email ~ '^[^@\s]+@[^@\s]+\.[^@\s]+$'),
    CONSTRAINT ck_suppliers_currency CHECK (default_currency IN ('USD', 'EUR', 'GBP')),
    CONSTRAINT ck_suppliers_payment_terms CHECK (payment_terms_days BETWEEN 0 AND 180),
    CONSTRAINT ck_suppliers_status CHECK (status IN ('ACTIVE', 'INACTIVE')),
    -- WF-02: INACTIVE exactly when a deactivation time is recorded.
    CONSTRAINT ck_suppliers_deactivation_consistent CHECK ((status = 'INACTIVE') = (deactivated_at IS NOT NULL)),
    CONSTRAINT ck_suppliers_version CHECK (version >= 0)
);

-- Filtered, name-sorted supplier list (the main screen query).
CREATE INDEX ix_suppliers_workspace_status_name ON suppliers (workspace_id, status, name);
-- Foreign-key indexes (PostgreSQL does not create them automatically).
CREATE INDEX ix_suppliers_workspace_created_by ON suppliers (workspace_id, created_by_actor_id);
CREATE INDEX ix_suppliers_workspace_updated_by ON suppliers (workspace_id, updated_by_actor_id);
