-- V7: goods receipts (Phase 5). See docs/database-data-dictionary.md (Module E), docs/business-workflows.md §3.3
-- (WF-20..WF-23) and docs/database-constraints.md §5 (receipts are posted under the PO row lock).
-- Receipts are immutable once posted (WF-23): no update columns, and an update trigger rejects changes.

CREATE TABLE goods_receipts (
    id                  uuid          NOT NULL,
    workspace_id        uuid          NOT NULL,
    purchase_order_id   uuid          NOT NULL,
    receipt_number      varchar(20)   NOT NULL,
    received_date       date          NOT NULL,
    notes               varchar(1000) NULL,
    created_at          timestamptz   NOT NULL,
    created_by_actor_id uuid          NULL,     -- NULL = SYSTEM (seed)

    CONSTRAINT pk_goods_receipts PRIMARY KEY (id),
    CONSTRAINT fk_goods_receipts_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_goods_receipts_workspace_id UNIQUE (workspace_id, id),
    -- Target of the "same parent" FK from goods_receipt_items: a receipt line must be on the receipt's own PO.
    CONSTRAINT uk_goods_receipts_workspace_id_order UNIQUE (workspace_id, id, purchase_order_id),
    CONSTRAINT uk_goods_receipts_workspace_number UNIQUE (workspace_id, receipt_number),
    CONSTRAINT fk_goods_receipts_order
        FOREIGN KEY (workspace_id, purchase_order_id) REFERENCES purchase_orders (workspace_id, id),
    CONSTRAINT fk_goods_receipts_created_by
        FOREIGN KEY (workspace_id, created_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT ck_goods_receipts_number CHECK (receipt_number ~ '^GR-[0-9]{6,}$')
);

CREATE INDEX ix_goods_receipts_workspace_order ON goods_receipts (workspace_id, purchase_order_id);
CREATE INDEX ix_goods_receipts_workspace_date ON goods_receipts (workspace_id, received_date DESC);
CREATE INDEX ix_goods_receipts_workspace_created_by ON goods_receipts (workspace_id, created_by_actor_id);

CREATE TABLE goods_receipt_items (
    id                     uuid          NOT NULL,
    workspace_id           uuid          NOT NULL,
    goods_receipt_id       uuid          NOT NULL,
    -- Intentional copy of the receipt's PO: both composite FKs below share it, so the database itself proves
    -- that the receipt and the received PO line belong to the same purchase order.
    purchase_order_id      uuid          NOT NULL,
    purchase_order_item_id uuid          NOT NULL,
    quantity_received      numeric(12,3) NOT NULL,

    CONSTRAINT pk_goods_receipt_items PRIMARY KEY (id),
    CONSTRAINT fk_goods_receipt_items_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_goods_receipt_items_workspace_id UNIQUE (workspace_id, id),
    CONSTRAINT fk_goods_receipt_items_receipt
        FOREIGN KEY (workspace_id, goods_receipt_id, purchase_order_id)
        REFERENCES goods_receipts (workspace_id, id, purchase_order_id),
    CONSTRAINT fk_goods_receipt_items_order_item
        FOREIGN KEY (workspace_id, purchase_order_id, purchase_order_item_id)
        REFERENCES purchase_order_items (workspace_id, purchase_order_id, id),
    CONSTRAINT uk_goods_receipt_items_line UNIQUE (goods_receipt_id, purchase_order_item_id),
    CONSTRAINT ck_goods_receipt_items_quantity CHECK (quantity_received > 0)
);

CREATE INDEX ix_goods_receipt_items_workspace_receipt ON goods_receipt_items (workspace_id, goods_receipt_id);
-- Cumulative received quantity per PO line (over-receipt check, progress, matching) as an index-only scan.
CREATE INDEX ix_goods_receipt_items_workspace_order_item
    ON goods_receipt_items (workspace_id, purchase_order_item_id) INCLUDE (quantity_received);
CREATE INDEX ix_goods_receipt_items_workspace_order_line
    ON goods_receipt_items (workspace_id, purchase_order_id, purchase_order_item_id);

-- Posted receipts are history (WF-23): reject updates. Deletes stay possible for workspace cleanup (cascade).
CREATE FUNCTION reject_update() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION '% rows are immutable', TG_TABLE_NAME USING ERRCODE = 'restrict_violation';
END;
$$;

CREATE TRIGGER trg_goods_receipts_immutable
    BEFORE UPDATE ON goods_receipts FOR EACH ROW EXECUTE FUNCTION reject_update();
CREATE TRIGGER trg_goods_receipt_items_immutable
    BEFORE UPDATE ON goods_receipt_items FOR EACH ROW EXECUTE FUNCTION reject_update();

-- Seed version 4 adds receipts on PO-000001..PO-000004 (WorkspaceSeedService.SEED_VERSION = 4).
INSERT INTO demo_seed_versions (seed_version, description, introduced_in) VALUES
    (4, 'Identities + suppliers + purchase orders + goods receipts (full and partial)', 'Phase 5');
