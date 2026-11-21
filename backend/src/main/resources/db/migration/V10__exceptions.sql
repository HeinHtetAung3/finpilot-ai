-- V10: AP exceptions and their event timeline (Phase 7). See docs/database-data-dictionary.md (Module H) and
-- docs/business-workflows.md §3.5 (WF-40..WF-44).
-- Exceptions are opened and resolved only by matching runs (WF-41: no manual resolve, no waivers in the MVP);
-- people investigate with notes. Exceptions belong to their draft invoice and go with it if the draft is discarded.

CREATE TABLE ap_exceptions (
    id                    uuid         NOT NULL,
    workspace_id          uuid         NOT NULL,
    invoice_id            uuid         NOT NULL,
    code                  varchar(40)  NOT NULL,
    severity              varchar(10)  NOT NULL,
    invoice_line_number   integer      NULL,       -- NULL = header-level issue
    purchase_order_line_number integer NULL,
    -- Latest explanation, refreshed by every run that still finds the issue (the runs keep the full history).
    expected_value        varchar(100) NULL,
    actual_value          varchar(100) NULL,
    message               varchar(300) NOT NULL,
    status                varchar(20)  NOT NULL DEFAULT 'OPEN',
    assigned_to_actor_id  uuid         NULL,
    opened_by_run_id      uuid         NOT NULL,
    last_seen_run_id      uuid         NOT NULL,
    resolved_by_run_id    uuid         NULL,
    previous_exception_id uuid         NULL,       -- the same issue, resolved earlier and now back
    opened_at             timestamptz  NOT NULL,
    resolved_at           timestamptz  NULL,
    resolution_type       varchar(30)  NULL,
    version               bigint       NOT NULL DEFAULT 0,

    CONSTRAINT pk_ap_exceptions PRIMARY KEY (id),
    CONSTRAINT fk_ap_exceptions_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_ap_exceptions_workspace_id UNIQUE (workspace_id, id),
    CONSTRAINT fk_ap_exceptions_invoice
        FOREIGN KEY (workspace_id, invoice_id) REFERENCES invoices (workspace_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_ap_exceptions_assigned_to
        FOREIGN KEY (workspace_id, assigned_to_actor_id) REFERENCES demo_actors (workspace_id, id),
    -- Runs and exceptions disappear only together, with their draft or workspace. Cascading the run references
    -- keeps that one delete valid whichever path PostgreSQL follows first (invoice → runs, invoice → exceptions).
    CONSTRAINT fk_ap_exceptions_opened_by_run
        FOREIGN KEY (workspace_id, opened_by_run_id) REFERENCES matching_runs (workspace_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_ap_exceptions_last_seen_run
        FOREIGN KEY (workspace_id, last_seen_run_id) REFERENCES matching_runs (workspace_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_ap_exceptions_resolved_by_run
        FOREIGN KEY (workspace_id, resolved_by_run_id) REFERENCES matching_runs (workspace_id, id)
        ON DELETE CASCADE,
    CONSTRAINT fk_ap_exceptions_previous
        FOREIGN KEY (workspace_id, previous_exception_id) REFERENCES ap_exceptions (workspace_id, id)
        ON DELETE CASCADE,
    CONSTRAINT ck_ap_exceptions_code CHECK (code IN ('PO_NOT_FOUND', 'PO_NOT_ISSUED', 'SUPPLIER_MISMATCH',
        'CURRENCY_MISMATCH', 'LINE_NOT_FOUND', 'MISSING_GOODS_RECEIPT', 'QUANTITY_EXCEEDS_RECEIPTS',
        'UNIT_PRICE_MISMATCH', 'TOTAL_MISMATCH', 'DUPLICATE_INVOICE')),
    CONSTRAINT ck_ap_exceptions_severity CHECK (severity IN ('BLOCKING', 'WARNING')),
    CONSTRAINT ck_ap_exceptions_line CHECK (invoice_line_number IS NULL OR invoice_line_number > 0),
    -- No WAIVED status (BD-6): exceptions clear only when a matching run no longer finds them.
    CONSTRAINT ck_ap_exceptions_status CHECK (status IN ('OPEN', 'RESOLVED')),
    CONSTRAINT ck_ap_exceptions_resolved_consistent CHECK (
        (status = 'RESOLVED') = (resolved_at IS NOT NULL AND resolved_by_run_id IS NOT NULL)
        AND (resolution_type IS NULL) = (resolved_at IS NULL)),
    CONSTRAINT ck_ap_exceptions_resolution_type CHECK (resolution_type IS NULL OR resolution_type = 'DATA_CORRECTED'),
    CONSTRAINT ck_ap_exceptions_version CHECK (version >= 0)
);

-- WF-40: at most one OPEN exception per (invoice, code, line); a header-level issue (NULL line) counts as a value.
CREATE UNIQUE INDEX uk_ap_exceptions_open
    ON ap_exceptions (invoice_id, code, invoice_line_number) NULLS NOT DISTINCT
    WHERE status = 'OPEN';
CREATE INDEX ix_ap_exceptions_workspace_status_opened ON ap_exceptions (workspace_id, status, opened_at DESC);
CREATE INDEX ix_ap_exceptions_workspace_invoice ON ap_exceptions (workspace_id, invoice_id);
CREATE INDEX ix_ap_exceptions_workspace_assigned_open ON ap_exceptions (workspace_id, assigned_to_actor_id)
    WHERE status = 'OPEN';
CREATE INDEX ix_ap_exceptions_workspace_opened_run ON ap_exceptions (workspace_id, opened_by_run_id);
CREATE INDEX ix_ap_exceptions_workspace_last_seen_run ON ap_exceptions (workspace_id, last_seen_run_id);
CREATE INDEX ix_ap_exceptions_workspace_resolved_run ON ap_exceptions (workspace_id, resolved_by_run_id);
CREATE INDEX ix_ap_exceptions_workspace_previous ON ap_exceptions (workspace_id, previous_exception_id);

CREATE TABLE ap_exception_events (
    id                   uuid          NOT NULL,
    workspace_id         uuid          NOT NULL,
    exception_id         uuid          NOT NULL,
    event_type           varchar(20)   NOT NULL,
    actor_id             uuid          NULL,      -- NULL = SYSTEM (a matching run)
    note                 varchar(1000) NULL,
    assigned_to_actor_id uuid          NULL,
    matching_run_id      uuid          NULL,
    occurred_at          timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT pk_ap_exception_events PRIMARY KEY (id),
    CONSTRAINT fk_ap_exception_events_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_ap_exception_events_workspace_id UNIQUE (workspace_id, id),
    CONSTRAINT fk_ap_exception_events_exception
        FOREIGN KEY (workspace_id, exception_id) REFERENCES ap_exceptions (workspace_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_ap_exception_events_actor
        FOREIGN KEY (workspace_id, actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT fk_ap_exception_events_assigned_to
        FOREIGN KEY (workspace_id, assigned_to_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT fk_ap_exception_events_run
        FOREIGN KEY (workspace_id, matching_run_id) REFERENCES matching_runs (workspace_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_ap_exception_events_type CHECK (event_type IN ('OPENED', 'NOTE_ADDED', 'ASSIGNED', 'RESOLVED')),
    -- Each event type carries exactly what it needs (WF-43: notes are real text).
    CONSTRAINT ck_ap_exception_events_note
        CHECK ((event_type = 'NOTE_ADDED') = (note IS NOT NULL)
               AND (note IS NULL OR char_length(btrim(note)) >= 3)),
    CONSTRAINT ck_ap_exception_events_assigned CHECK ((event_type = 'ASSIGNED') = (assigned_to_actor_id IS NOT NULL)),
    CONSTRAINT ck_ap_exception_events_run
        CHECK ((event_type IN ('OPENED', 'RESOLVED')) = (matching_run_id IS NOT NULL))
);

CREATE INDEX ix_ap_exception_events_workspace_exception
    ON ap_exception_events (workspace_id, exception_id, occurred_at);
CREATE INDEX ix_ap_exception_events_workspace_actor ON ap_exception_events (workspace_id, actor_id);
CREATE INDEX ix_ap_exception_events_workspace_assigned ON ap_exception_events (workspace_id, assigned_to_actor_id);
CREATE INDEX ix_ap_exception_events_workspace_run ON ap_exception_events (workspace_id, matching_run_id);

-- The investigation timeline is append-only.
CREATE TRIGGER trg_ap_exception_events_immutable
    BEFORE UPDATE ON ap_exception_events FOR EACH ROW EXECUTE FUNCTION reject_update();

-- Seed version 6 runs matching on the seeded drafts, so the demo starts with real open exceptions.
INSERT INTO demo_seed_versions (seed_version, description, introduced_in) VALUES
    (6, 'Seed 5 + matching runs on the drafts: AP-000001 matched, AP-000002 and AP-000003 with open exceptions',
     'Phase 7');
