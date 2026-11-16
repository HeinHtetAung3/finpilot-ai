-- V6: catalogue of synthetic seed data sets (Phase 5). See docs/database-data-dictionary.md (Module A)
-- and docs/database-migration-plan.md §3.
-- Global reference data (not workspace-owned). Each workspace records the data set it was seeded from; the new FK
-- makes an unknown version impossible. V1 is not edited: the FK is added to demo_workspaces here.

CREATE TABLE demo_seed_versions (
    seed_version  integer      NOT NULL,
    description   varchar(300) NOT NULL,
    introduced_in varchar(40)  NOT NULL,
    created_at    timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT pk_demo_seed_versions PRIMARY KEY (seed_version),
    CONSTRAINT ck_demo_seed_versions_positive CHECK (seed_version > 0),
    CONSTRAINT ck_demo_seed_versions_description CHECK (char_length(btrim(description)) >= 1)
);

COMMENT ON TABLE demo_seed_versions IS
    'Synthetic seed data sets; one row per WorkspaceSeedService.SEED_VERSION, inserted by migrations only';

-- Back-fill every version that existing workspaces may already carry, before the FK is added.
INSERT INTO demo_seed_versions (seed_version, description, introduced_in) VALUES
    (1, 'Demo identities: AP Clerk, Approver, Finance Manager', 'Phase 3'),
    (2, 'Identities + synthetic suppliers', 'Phase 4'),
    (3, 'Identities + suppliers + purchase orders (draft, issued, cancelled)', 'Phase 5');

-- NOT VALID + VALIDATE: existing rows are checked without holding a long exclusive lock.
-- NO ACTION: a seed version still in use cannot be removed from the catalogue.
ALTER TABLE demo_workspaces
    ADD CONSTRAINT fk_demo_workspaces_seed_version
        FOREIGN KEY (seed_version) REFERENCES demo_seed_versions (seed_version) NOT VALID;

ALTER TABLE demo_workspaces VALIDATE CONSTRAINT fk_demo_workspaces_seed_version;

CREATE INDEX ix_demo_workspaces_seed_version ON demo_workspaces (seed_version);
