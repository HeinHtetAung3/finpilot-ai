-- V9: three-way matching (Phase 7). See docs/database-data-dictionary.md (Module G) and
-- docs/business-workflows.md §4 (rules M1–M10) and §3.7 (WF-60..WF-62).
-- Every run is an immutable record of what was checked and found: rule version, tolerance, the invoice version and
-- a per-line snapshot of the values compared. Re-running never edits an earlier run.

CREATE TABLE matching_rule_versions (
    rule_version            integer      NOT NULL,
    description             varchar(300) NOT NULL,
    price_tolerance_percent numeric(5,2) NOT NULL DEFAULT 0,
    is_current              boolean      NOT NULL DEFAULT false,
    introduced_at           timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT pk_matching_rule_versions PRIMARY KEY (rule_version),
    CONSTRAINT ck_matching_rule_versions_positive CHECK (rule_version > 0),
    CONSTRAINT ck_matching_rule_versions_tolerance CHECK (price_tolerance_percent BETWEEN 0 AND 100)
);

-- Exactly one rule version is in use.
CREATE UNIQUE INDEX uk_matching_rule_versions_current ON matching_rule_versions (is_current) WHERE is_current;

INSERT INTO matching_rule_versions (rule_version, description, price_tolerance_percent, is_current) VALUES
    (1, 'M1–M10: PO link, PO issued, supplier, currency, PO line, receipt present, unbilled received quantity, '
        || 'unit price (0 % tolerance, BD-5), totals, duplicate number', 0, true);

CREATE TABLE matching_runs (
    id                      uuid         NOT NULL,
    workspace_id            uuid         NOT NULL,
    invoice_id              uuid         NOT NULL,
    run_number              integer      NOT NULL,
    rule_version            integer      NOT NULL,
    price_tolerance_percent numeric(5,2) NOT NULL,   -- snapshot of the tolerance applied (BD-18)
    invoice_revision        integer      NOT NULL,
    invoice_version         bigint       NOT NULL,
    trigger                 varchar(20)  NOT NULL,
    outcome                 varchar(20)  NOT NULL,
    checked_at              timestamptz  NOT NULL,
    initiated_by_actor_id   uuid         NULL,       -- NULL = SYSTEM (seed)

    CONSTRAINT pk_matching_runs PRIMARY KEY (id),
    CONSTRAINT fk_matching_runs_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_matching_runs_workspace_id UNIQUE (workspace_id, id),
    CONSTRAINT fk_matching_runs_invoice
        FOREIGN KEY (workspace_id, invoice_id) REFERENCES invoices (workspace_id, id) ON DELETE CASCADE,
    CONSTRAINT uk_matching_runs_number UNIQUE (invoice_id, run_number),
    CONSTRAINT fk_matching_runs_rule_version
        FOREIGN KEY (rule_version) REFERENCES matching_rule_versions (rule_version),
    CONSTRAINT fk_matching_runs_initiated_by
        FOREIGN KEY (workspace_id, initiated_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT ck_matching_runs_number CHECK (run_number > 0),
    CONSTRAINT ck_matching_runs_tolerance CHECK (price_tolerance_percent >= 0),
    CONSTRAINT ck_matching_runs_trigger CHECK (trigger IN ('MANUAL', 'SUBMIT')),
    CONSTRAINT ck_matching_runs_outcome CHECK (outcome IN ('MATCHED', 'EXCEPTION'))
);

CREATE INDEX ix_matching_runs_workspace_invoice ON matching_runs (workspace_id, invoice_id, run_number DESC);
CREATE INDEX ix_matching_runs_workspace_initiated_by ON matching_runs (workspace_id, initiated_by_actor_id);

CREATE TABLE matching_line_results (
    id                         uuid          NOT NULL,
    workspace_id               uuid          NOT NULL,
    matching_run_id            uuid          NOT NULL,
    invoice_line_number        integer       NOT NULL,  -- stable snapshot reference to the line
    invoice_item_id            uuid          NULL,      -- live link while the draft line exists
    purchase_order_item_id     uuid          NULL,
    purchase_order_line_number integer       NULL,
    invoiced_quantity          numeric(12,3) NOT NULL,
    invoice_unit_price         numeric(19,4) NOT NULL,
    ordered_quantity           numeric(12,3) NULL,
    po_unit_price              numeric(19,4) NULL,
    received_quantity          numeric(12,3) NULL,
    previously_billed_quantity numeric(12,3) NULL,
    available_quantity         numeric(12,3) NULL,      -- received − billed on other submitted invoices
    outcome                    varchar(20)   NOT NULL,

    CONSTRAINT pk_matching_line_results PRIMARY KEY (id),
    CONSTRAINT fk_matching_line_results_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_matching_line_results_workspace_id UNIQUE (workspace_id, id),
    CONSTRAINT fk_matching_line_results_run
        FOREIGN KEY (workspace_id, matching_run_id) REFERENCES matching_runs (workspace_id, id) ON DELETE CASCADE,
    CONSTRAINT uk_matching_line_results_line UNIQUE (matching_run_id, invoice_line_number),
    -- History survives a removed draft line or PO line: only the live link is cleared, the snapshot stays.
    CONSTRAINT fk_matching_line_results_invoice_item
        FOREIGN KEY (workspace_id, invoice_item_id) REFERENCES invoice_items (workspace_id, id)
        ON DELETE SET NULL (invoice_item_id),
    CONSTRAINT fk_matching_line_results_order_item
        FOREIGN KEY (workspace_id, purchase_order_item_id) REFERENCES purchase_order_items (workspace_id, id)
        ON DELETE SET NULL (purchase_order_item_id),
    CONSTRAINT ck_matching_line_results_line CHECK (invoice_line_number > 0),
    CONSTRAINT ck_matching_line_results_outcome CHECK (outcome IN ('MATCHED', 'DISCREPANCY'))
);

CREATE INDEX ix_matching_line_results_workspace_run ON matching_line_results (workspace_id, matching_run_id);
CREATE INDEX ix_matching_line_results_workspace_invoice_item
    ON matching_line_results (workspace_id, invoice_item_id);
CREATE INDEX ix_matching_line_results_workspace_order_item
    ON matching_line_results (workspace_id, purchase_order_item_id);

CREATE TABLE matching_discrepancies (
    id                      uuid         NOT NULL,
    workspace_id            uuid         NOT NULL,
    matching_run_id         uuid         NOT NULL,
    matching_line_result_id uuid         NULL,       -- NULL = header-level finding
    finding_number          integer      NOT NULL,   -- order of the finding within the run (rule order)
    code                    varchar(40)  NOT NULL,
    severity                varchar(10)  NOT NULL,
    invoice_line_number     integer      NULL,
    purchase_order_line_number integer      NULL,
    expected_value          varchar(100) NULL,
    actual_value            varchar(100) NULL,
    tolerance_percent       numeric(5,2) NULL,
    message                 varchar(300) NOT NULL,

    CONSTRAINT pk_matching_discrepancies PRIMARY KEY (id),
    CONSTRAINT fk_matching_discrepancies_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_matching_discrepancies_workspace_id UNIQUE (workspace_id, id),
    CONSTRAINT fk_matching_discrepancies_run
        FOREIGN KEY (workspace_id, matching_run_id) REFERENCES matching_runs (workspace_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_matching_discrepancies_line
        FOREIGN KEY (workspace_id, matching_line_result_id) REFERENCES matching_line_results (workspace_id, id)
        ON DELETE CASCADE,
    CONSTRAINT uk_matching_discrepancies_finding UNIQUE (matching_run_id, finding_number),
    CONSTRAINT ck_matching_discrepancies_finding CHECK (finding_number > 0),
    CONSTRAINT ck_matching_discrepancies_code CHECK (code IN ('PO_NOT_FOUND', 'PO_NOT_ISSUED', 'SUPPLIER_MISMATCH',
        'CURRENCY_MISMATCH', 'LINE_NOT_FOUND', 'MISSING_GOODS_RECEIPT', 'QUANTITY_EXCEEDS_RECEIPTS',
        'UNIT_PRICE_MISMATCH', 'TOTAL_MISMATCH', 'DUPLICATE_INVOICE')),
    CONSTRAINT ck_matching_discrepancies_severity CHECK (severity IN ('BLOCKING', 'WARNING')),
    CONSTRAINT ck_matching_discrepancies_line CHECK (invoice_line_number IS NULL OR invoice_line_number > 0),
    -- A line-level finding names its line; a header-level one does not.
    CONSTRAINT ck_matching_discrepancies_level
        CHECK ((matching_line_result_id IS NULL) = (invoice_line_number IS NULL)),
    CONSTRAINT ck_matching_discrepancies_message CHECK (char_length(btrim(message)) >= 1)
);

CREATE INDEX ix_matching_discrepancies_workspace_run ON matching_discrepancies (workspace_id, matching_run_id);
CREATE INDEX ix_matching_discrepancies_workspace_line
    ON matching_discrepancies (workspace_id, matching_line_result_id);

-- Runs are history (WF-60): reject updates. Deletes cascade only with the invoice draft or the workspace.
CREATE TRIGGER trg_matching_runs_immutable
    BEFORE UPDATE ON matching_runs FOR EACH ROW EXECUTE FUNCTION reject_update();
CREATE TRIGGER trg_matching_line_results_immutable
    BEFORE UPDATE OF workspace_id, matching_run_id, invoice_line_number, purchase_order_line_number,
        invoiced_quantity, invoice_unit_price, ordered_quantity, po_unit_price, received_quantity,
        previously_billed_quantity, available_quantity, outcome
    ON matching_line_results FOR EACH ROW EXECUTE FUNCTION reject_update();
CREATE TRIGGER trg_matching_discrepancies_immutable
    BEFORE UPDATE ON matching_discrepancies FOR EACH ROW EXECUTE FUNCTION reject_update();
