-- V8: invoices, invoice lines and document metadata (Phase 6). See docs/database-data-dictionary.md (Module F),
-- docs/business-workflows.md §3.4 (WF-30..WF-36) and docs/database-constraints.md §2 (invoice-number strategy).
-- Amounts on the header are *stated by the supplier* (as printed); whether they add up is checked by matching
-- (rule M9, Phase 7), so drafts may hold inconsistent totals on purpose.

CREATE TABLE invoices (
    id                                 uuid          NOT NULL,
    workspace_id                       uuid          NOT NULL,
    reference                          varchar(20)   NOT NULL,
    supplier_id                        uuid          NOT NULL,
    purchase_order_id                  uuid          NULL,      -- NULL allowed on drafts (D-F1)
    supplier_invoice_number            varchar(50)   NOT NULL,
    supplier_invoice_number_normalized varchar(50)   NOT NULL,
    invoice_date                       date          NOT NULL,
    due_date                           date          NULL,
    currency                           varchar(3)    NOT NULL,
    subtotal_amount                    numeric(19,2) NOT NULL,
    tax_amount                         numeric(19,2) NOT NULL,
    total_amount                       numeric(19,2) NOT NULL,
    status                             varchar(20)   NOT NULL,
    match_status                       varchar(20)   NOT NULL DEFAULT 'NOT_RUN',
    source                             varchar(20)   NOT NULL DEFAULT 'MANUAL',
    revision                           integer       NOT NULL DEFAULT 1,
    notes                              varchar(1000) NULL,
    payment_ready_at                   timestamptz   NULL,
    payment_ready_by_actor_id          uuid          NULL,
    version                            bigint        NOT NULL DEFAULT 0,
    created_at                         timestamptz   NOT NULL,
    created_by_actor_id                uuid          NULL,      -- NULL = SYSTEM (seed)
    updated_at                         timestamptz   NOT NULL,
    updated_by_actor_id                uuid          NULL,

    CONSTRAINT pk_invoices PRIMARY KEY (id),
    CONSTRAINT fk_invoices_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_invoices_workspace_id UNIQUE (workspace_id, id),
    CONSTRAINT uk_invoices_workspace_reference UNIQUE (workspace_id, reference),
    CONSTRAINT fk_invoices_supplier
        FOREIGN KEY (workspace_id, supplier_id) REFERENCES suppliers (workspace_id, id),
    CONSTRAINT fk_invoices_order
        FOREIGN KEY (workspace_id, purchase_order_id) REFERENCES purchase_orders (workspace_id, id),
    CONSTRAINT fk_invoices_payment_ready_by
        FOREIGN KEY (workspace_id, payment_ready_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT fk_invoices_created_by
        FOREIGN KEY (workspace_id, created_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT fk_invoices_updated_by
        FOREIGN KEY (workspace_id, updated_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT ck_invoices_reference CHECK (reference ~ '^AP-[0-9]{6,}$'),
    CONSTRAINT ck_invoices_number CHECK (char_length(btrim(supplier_invoice_number)) >= 1),
    -- BD-13: uppercase alphanumerics only (leading zeros kept), so "inv-001 / 2026" and "INV0012026" collide.
    CONSTRAINT ck_invoices_number_normalized CHECK (supplier_invoice_number_normalized ~ '^[A-Z0-9]{1,50}$'),
    CONSTRAINT ck_invoices_due_date CHECK (due_date IS NULL OR due_date >= invoice_date),
    CONSTRAINT ck_invoices_currency CHECK (currency IN ('USD', 'EUR', 'GBP')),
    CONSTRAINT ck_invoices_amounts CHECK (subtotal_amount >= 0 AND tax_amount >= 0 AND total_amount >= 0),
    CONSTRAINT ck_invoices_status
        CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'REJECTED', 'PAYMENT_READY')),
    CONSTRAINT ck_invoices_match_status CHECK (match_status IN ('NOT_RUN', 'MATCHED', 'EXCEPTION', 'OUTDATED')),
    CONSTRAINT ck_invoices_source CHECK (source IN ('MANUAL', 'AI_EXTRACTION')),
    CONSTRAINT ck_invoices_revision CHECK (revision >= 1),
    -- WF-33: payment-ready is recorded exactly when the status says so (a status only; no payment exists).
    CONSTRAINT ck_invoices_payment_ready CHECK ((status = 'PAYMENT_READY') = (payment_ready_at IS NOT NULL)),
    CONSTRAINT ck_invoices_version CHECK (version >= 0)
);

-- Duplicate protection (docs/database-constraints.md §2): accepted invoices are unique per supplier and normalised
-- number, so two concurrent submissions cannot both succeed; drafts and rejected invoices may share a number.
CREATE UNIQUE INDEX uk_invoices_accepted_number
    ON invoices (workspace_id, supplier_id, supplier_invoice_number_normalized)
    WHERE status IN ('PENDING_APPROVAL', 'APPROVED', 'PAYMENT_READY');
-- Duplicate lookup including drafts (warnings now, rule M10 in Phase 7).
CREATE INDEX ix_invoices_workspace_supplier_number
    ON invoices (workspace_id, supplier_id, supplier_invoice_number_normalized);
CREATE INDEX ix_invoices_workspace_status_date ON invoices (workspace_id, status, invoice_date DESC);
CREATE INDEX ix_invoices_workspace_order ON invoices (workspace_id, purchase_order_id);
CREATE INDEX ix_invoices_workspace_payment_ready_by ON invoices (workspace_id, payment_ready_by_actor_id);
CREATE INDEX ix_invoices_workspace_created_by ON invoices (workspace_id, created_by_actor_id);
CREATE INDEX ix_invoices_workspace_updated_by ON invoices (workspace_id, updated_by_actor_id);

CREATE TABLE invoice_items (
    id                     uuid          NOT NULL,
    workspace_id           uuid          NOT NULL,
    invoice_id             uuid          NOT NULL,
    line_number            integer       NOT NULL,
    -- The PO line being billed. That it belongs to *the invoice's* PO is checked by matching (D-F2), because a
    -- draft may change its PO; NULL is reported as LINE_NOT_FOUND.
    purchase_order_item_id uuid          NULL,
    description            varchar(300)  NOT NULL,
    quantity               numeric(12,3) NOT NULL,
    unit_price             numeric(19,4) NOT NULL,
    line_amount            numeric(19,2) NOT NULL,

    CONSTRAINT pk_invoice_items PRIMARY KEY (id),
    CONSTRAINT fk_invoice_items_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_invoice_items_workspace_id UNIQUE (workspace_id, id),
    CONSTRAINT fk_invoice_items_invoice
        FOREIGN KEY (workspace_id, invoice_id) REFERENCES invoices (workspace_id, id),
    CONSTRAINT fk_invoice_items_order_item
        FOREIGN KEY (workspace_id, purchase_order_item_id) REFERENCES purchase_order_items (workspace_id, id),
    CONSTRAINT uk_invoice_items_line UNIQUE (invoice_id, line_number),
    CONSTRAINT ck_invoice_items_line_number CHECK (line_number > 0),
    CONSTRAINT ck_invoice_items_description CHECK (char_length(btrim(description)) >= 1),
    CONSTRAINT ck_invoice_items_quantity CHECK (quantity > 0),
    CONSTRAINT ck_invoice_items_unit_price CHECK (unit_price >= 0),
    -- Same server-side rounding rule as PO lines (HALF_UP to 2 decimals; BD-3), guaranteed by the database.
    CONSTRAINT ck_invoice_items_line_amount CHECK (line_amount = round(quantity * unit_price, 2))
);

CREATE INDEX ix_invoice_items_workspace_invoice ON invoice_items (workspace_id, invoice_id);
-- Billed quantity per PO line (unbilled-received check, rule M7) as an index-only scan.
CREATE INDEX ix_invoice_items_workspace_order_item
    ON invoice_items (workspace_id, purchase_order_item_id) INCLUDE (quantity);

-- Document metadata only; file contents live in DocumentStorage under a random key (security-design §10).
-- The upload endpoints arrive in the next Phase 6 slice; the table is created now as planned for V8.
CREATE TABLE invoice_documents (
    id                   uuid         NOT NULL,
    workspace_id         uuid         NOT NULL,
    invoice_id           uuid         NOT NULL,
    storage_key          varchar(200) NOT NULL,
    original_filename    varchar(255) NOT NULL,
    media_type           varchar(50)  NOT NULL,
    size_bytes           bigint       NOT NULL,
    sha256               bytea        NOT NULL,
    uploaded_at          timestamptz  NOT NULL,
    uploaded_by_actor_id uuid         NULL,

    CONSTRAINT pk_invoice_documents PRIMARY KEY (id),
    CONSTRAINT fk_invoice_documents_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_invoice_documents_workspace_id UNIQUE (workspace_id, id),
    CONSTRAINT uk_invoice_documents_storage_key UNIQUE (storage_key),
    CONSTRAINT fk_invoice_documents_invoice
        FOREIGN KEY (workspace_id, invoice_id) REFERENCES invoices (workspace_id, id),
    CONSTRAINT fk_invoice_documents_uploaded_by
        FOREIGN KEY (workspace_id, uploaded_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT ck_invoice_documents_filename CHECK (char_length(btrim(original_filename)) >= 1),
    CONSTRAINT ck_invoice_documents_media_type
        CHECK (media_type IN ('application/pdf', 'image/png', 'image/jpeg')),
    CONSTRAINT ck_invoice_documents_size CHECK (size_bytes BETWEEN 1 AND 5242880),
    CONSTRAINT ck_invoice_documents_sha256 CHECK (octet_length(sha256) = 32)
);

CREATE INDEX ix_invoice_documents_workspace_invoice ON invoice_documents (workspace_id, invoice_id);
CREATE INDEX ix_invoice_documents_workspace_uploaded_by ON invoice_documents (workspace_id, uploaded_by_actor_id);

-- Seed version 5 adds three draft invoices for the matching scenarios (WorkspaceSeedService.SEED_VERSION = 5).
INSERT INTO demo_seed_versions (seed_version, description, introduced_in) VALUES
    (5, 'Seed 4 + three draft invoices (clean match, quantity above receipts, price mismatch)', 'Phase 6');
