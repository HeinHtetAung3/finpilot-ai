-- V5: purchase orders and their lines (Phase 5). See docs/database-design.md §3.8–3.9 and
-- docs/business-workflows.md §3.2 (WF-10..WF-14).
-- As in V4: currency is varchar(3) and line_number is integer (exact Hibernate validation without custom mappings).

CREATE TABLE purchase_orders (
    id                     uuid          NOT NULL,
    workspace_id           uuid          NOT NULL,
    po_number              varchar(20)   NOT NULL,
    supplier_id            uuid          NOT NULL,
    currency               varchar(3)    NOT NULL,
    order_date             date          NOT NULL,
    expected_delivery_date date          NULL,
    status                 varchar(20)   NOT NULL,
    notes                  varchar(1000) NULL,
    issued_at              timestamptz   NULL,
    issued_by_actor_id     uuid          NULL,
    cancelled_at           timestamptz   NULL,
    cancel_reason          varchar(500)  NULL,
    closed_at              timestamptz   NULL,     -- short close (decision D-D2); transition arrives with receipts
    close_reason           varchar(500)  NULL,
    version               bigint        NOT NULL DEFAULT 0,
    created_at             timestamptz   NOT NULL,
    created_by_actor_id    uuid          NULL,     -- NULL = SYSTEM (seed)
    updated_at             timestamptz   NOT NULL,
    updated_by_actor_id    uuid          NULL,

    CONSTRAINT pk_purchase_orders PRIMARY KEY (id),
    CONSTRAINT fk_purchase_orders_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_purchase_orders_workspace_id UNIQUE (workspace_id, id),
    -- WF-13: readable numbers, unique per workspace.
    CONSTRAINT uk_purchase_orders_workspace_number UNIQUE (workspace_id, po_number),
    -- The supplier must belong to the same workspace (composite FK).
    CONSTRAINT fk_purchase_orders_supplier
        FOREIGN KEY (workspace_id, supplier_id) REFERENCES suppliers (workspace_id, id),
    CONSTRAINT fk_purchase_orders_issued_by
        FOREIGN KEY (workspace_id, issued_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT fk_purchase_orders_created_by
        FOREIGN KEY (workspace_id, created_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT fk_purchase_orders_updated_by
        FOREIGN KEY (workspace_id, updated_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT ck_purchase_orders_number CHECK (po_number ~ '^PO-[0-9]{6,}$'),
    CONSTRAINT ck_purchase_orders_currency CHECK (currency IN ('USD', 'EUR', 'GBP')),
    CONSTRAINT ck_purchase_orders_delivery_date
        CHECK (expected_delivery_date IS NULL OR expected_delivery_date >= order_date),
    CONSTRAINT ck_purchase_orders_status
        CHECK (status IN ('DRAFT', 'ISSUED', 'PARTIALLY_RECEIVED', 'RECEIVED', 'CLOSED', 'CANCELLED')),
    -- Lifecycle consistency: every non-draft PO was issued; only cancelled POs have a cancellation (WF-12)
    -- and only closed POs have a close (D-D2).
    CONSTRAINT ck_purchase_orders_issued_consistent CHECK ((status = 'DRAFT') = (issued_at IS NULL)),
    CONSTRAINT ck_purchase_orders_cancel_consistent
        CHECK ((status = 'CANCELLED') = (cancelled_at IS NOT NULL)
               AND (cancelled_at IS NULL) = (cancel_reason IS NULL)),
    CONSTRAINT ck_purchase_orders_cancel_reason
        CHECK (cancel_reason IS NULL OR char_length(btrim(cancel_reason)) >= 10),
    CONSTRAINT ck_purchase_orders_close_consistent
        CHECK ((status = 'CLOSED') = (closed_at IS NOT NULL)
               AND (closed_at IS NULL) = (close_reason IS NULL)),
    CONSTRAINT ck_purchase_orders_close_reason
        CHECK (close_reason IS NULL OR char_length(btrim(close_reason)) >= 10),
    CONSTRAINT ck_purchase_orders_version CHECK (version >= 0)
);

CREATE INDEX ix_purchase_orders_workspace_status_date ON purchase_orders (workspace_id, status, order_date DESC);
CREATE INDEX ix_purchase_orders_workspace_supplier ON purchase_orders (workspace_id, supplier_id);
CREATE INDEX ix_purchase_orders_workspace_issued_by ON purchase_orders (workspace_id, issued_by_actor_id);
CREATE INDEX ix_purchase_orders_workspace_created_by ON purchase_orders (workspace_id, created_by_actor_id);
CREATE INDEX ix_purchase_orders_workspace_updated_by ON purchase_orders (workspace_id, updated_by_actor_id);

CREATE TABLE purchase_order_items (
    id                uuid          NOT NULL,
    workspace_id      uuid          NOT NULL,
    purchase_order_id uuid          NOT NULL,
    line_number       integer       NOT NULL,
    item_code         varchar(40)   NULL,
    description       varchar(300)  NOT NULL,
    quantity          numeric(12,3) NOT NULL,
    unit_of_measure   varchar(10)   NOT NULL,
    unit_price        numeric(19,4) NOT NULL,
    line_amount       numeric(19,2) NOT NULL,

    CONSTRAINT pk_purchase_order_items PRIMARY KEY (id),
    CONSTRAINT fk_purchase_order_items_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_purchase_order_items_workspace_id UNIQUE (workspace_id, id),
    -- Lets future receipt and invoice lines prove they belong to *this* PO (composite "same parent" FK).
    CONSTRAINT uk_purchase_order_items_workspace_po_id UNIQUE (workspace_id, purchase_order_id, id),
    CONSTRAINT fk_purchase_order_items_order
        FOREIGN KEY (workspace_id, purchase_order_id) REFERENCES purchase_orders (workspace_id, id),
    CONSTRAINT uk_purchase_order_items_line UNIQUE (purchase_order_id, line_number),
    CONSTRAINT ck_purchase_order_items_line_number CHECK (line_number > 0),
    CONSTRAINT ck_purchase_order_items_description CHECK (char_length(btrim(description)) >= 1),
    CONSTRAINT ck_purchase_order_items_quantity CHECK (quantity > 0),
    CONSTRAINT ck_purchase_order_items_unit_price CHECK (unit_price >= 0),
    -- The database itself guarantees the server-side rounding rule (HALF_UP to 2 decimals; BD-3).
    CONSTRAINT ck_purchase_order_items_line_amount CHECK (line_amount = round(quantity * unit_price, 2))
);

CREATE INDEX ix_purchase_order_items_workspace_order ON purchase_order_items (workspace_id, purchase_order_id);
