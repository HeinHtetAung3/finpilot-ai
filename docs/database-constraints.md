# FinPilot AI — Integrity Rules, Indexes and Concurrency

What the database guarantees, what the application guarantees inside transactions, which indexes exist and why,
and how concurrent requests stay correct. Columns: [database-data-dictionary.md](database-data-dictionary.md).

## 1. Who enforces what

| Rule | Database | Application (transactional) | Notes |
|---|---|---|---|
| Row belongs to the caller's workspace | Composite FKs prevent cross-workspace *links* | Workspace from the session; scoped repositories | Reads are protected by the application only (RLS: D-S1) |
| Valid status values / transitions | CHECK on the value set; consistency CHECKs (e.g. cancelled ⇔ reason) | Allowed *transitions* (DRAFT → ISSUED …) in domain methods | A CHECK sees one row, not the previous value |
| Positive quantities, non-negative prices | CHECK | Bean Validation (400 with field errors) | Both: friendly error first, guarantee last |
| Line amount = round(qty × price, 2) | CHECK | Computed in `Money.lineAmount` | Clients never send amounts |
| Unique business keys (code, PO/GR/AP numbers) | UNIQUE | Pre-check for a clear 409 | Constraint decides races |
| No duplicate *accepted* invoice | Partial UNIQUE | Matching flags duplicates among drafts too | Drafts may coexist until submission |
| One open exception per issue | Partial UNIQUE `NULLS NOT DISTINCT` | Matching upserts | — |
| One pending approval per invoice; one request per revision | Partial UNIQUE / UNIQUE | Submit checks state | — |
| One decision per request | UNIQUE | Request row locked; status checked | — |
| Maker ≠ checker | CHECK + same-parent composite FK | Service rejects with `409 SELF_APPROVAL_NOT_ALLOWED` | Role (APPROVER) checked by `@PreAuthorize` |
| Received ≤ ordered (cumulative) | — (aggregate) | Sum + check under PO row lock | Concurrency test |
| Billed ≤ received − already billed | — (aggregate) | Matching under PO row lock at submission | Concurrency test |
| Supplier active for new PO/invoice | — (cross-row state) | Service check (422) | Historical rows unaffected |
| Exception cleared only by re-matching | CHECK resolved ⇒ `resolved_by_run_id` | Only matching resolves | No waivers (BD-6) |
| Append-only history | `BEFORE UPDATE` triggers | Insert-only code paths | See §6 for limits |
| Hashed session tokens | CHECK length = 32 bytes | Token generated and hashed in Java | Raw token never reaches the DB |

**Principle:** the database stores only valid *states*; the application decides valid *actions*. Spring Security
decides *who* may act. Constraints never replace authorization.

## 2. Business keys and uniqueness

| Table | Unique key | Scope rule |
|---|---|---|
| demo_sessions | `token_hash` | Global (a token identifies exactly one session) |
| demo_actors | `(workspace_id, actor_key)` | One identity per slot per workspace |
| suppliers | `(workspace_id, supplier_code)` | Codes reusable across workspaces |
| purchase_orders | `(workspace_id, po_number)` | `PO-000001` per workspace |
| purchase_order_items | `(purchase_order_id, line_number)` | Line sequence |
| goods_receipts | `(workspace_id, receipt_number)` | `GR-000001` per workspace |
| goods_receipt_items | `(goods_receipt_id, purchase_order_item_id)` | A PO line once per receipt |
| invoices | `(workspace_id, reference)` | `AP-000001` per workspace |
| invoices | `(workspace_id, supplier_id, supplier_invoice_number_normalized) WHERE status IN ('PENDING_APPROVAL','APPROVED','PAYMENT_READY')` | **Accepted** invoices only |
| invoice_items | `(invoice_id, line_number)` | — |
| invoice_documents | `storage_key` | Global object key |
| matching_runs | `(invoice_id, run_number)` | — |
| matching_line_results | `(matching_run_id, invoice_line_number)` | — |
| matching_rule_versions | `(is_current) WHERE is_current` | Exactly one current version |
| ap_exceptions | `NULLS NOT DISTINCT (invoice_id, code, invoice_line_number) WHERE status = 'OPEN'` | Header-level (NULL line) included |
| approval_requests | `(invoice_id) WHERE status = 'PENDING'`; `(invoice_id, invoice_revision)` | — |
| approval_decisions | `approval_request_id` | — |
| ai_extracted_fields | `(extraction_run_id, field_path)` | — |

**Invoice-number strategy (Module F).**
- Normalise: uppercase, keep only `A–Z0–9` (`inv-001 / 2026` → `INV0012026`); leading zeros kept (BD-13).
- **Drafts and AI-imported drafts** may share a number. They are not yet financial commitments, and a visitor may
  legitimately be correcting one. Matching reports `DUPLICATE_INVOICE` against any other non-rejected invoice.
- **Accepted** invoices (pending approval, approved, payment-ready) are unique per supplier: the partial unique index
  makes two concurrent submissions of the same number impossible.
- **Rejected** invoices are excluded, so a corrected resubmission (revision) with the same number is allowed.

## 3. Representative DDL (illustrative, not executed)

```sql
-- Money rule verified by the database
CONSTRAINT ck_invoice_items_line_amount CHECK (line_amount = round(quantity * unit_price, 2));

-- Lifecycle consistency: payment-ready is recorded exactly when the status says so
CONSTRAINT ck_invoices_payment_ready
    CHECK ((status = 'PAYMENT_READY') = (payment_ready_at IS NOT NULL));

-- Accepted duplicates are impossible, drafts are free
CREATE UNIQUE INDEX uk_invoices_accepted_number
    ON invoices (workspace_id, supplier_id, supplier_invoice_number_normalized)
    WHERE status IN ('PENDING_APPROVAL', 'APPROVED', 'PAYMENT_READY');

-- One open exception per (invoice, code, line); NULL line counts as a value
CREATE UNIQUE INDEX uk_ap_exceptions_open
    ON ap_exceptions (invoice_id, code, invoice_line_number) NULLS NOT DISTINCT
    WHERE status = 'OPEN';

-- Maker-checker in the database
CONSTRAINT fk_approval_decisions_request
    FOREIGN KEY (workspace_id, approval_request_id, submitted_by_actor_id)
    REFERENCES approval_requests (workspace_id, id, submitted_by_actor_id),
CONSTRAINT ck_approval_decisions_maker_checker
    CHECK (decided_by_actor_id <> submitted_by_actor_id),
CONSTRAINT uk_approval_decisions_request UNIQUE (approval_request_id);

-- History snapshot survives a removed draft line
CONSTRAINT fk_matching_line_results_invoice_item
    FOREIGN KEY (workspace_id, invoice_item_id) REFERENCES invoice_items (workspace_id, id)
    ON DELETE SET NULL (invoice_item_id);

-- Append-only (same function pattern as audit_logs in V3)
CREATE TRIGGER trg_approval_decisions_append_only
    BEFORE UPDATE ON approval_decisions FOR EACH ROW EXECUTE FUNCTION reject_update();
```

## 4. Indexes by query pattern

Every index below starts with `workspace_id` unless noted, because every application query is workspace-scoped.
Indexes that only duplicate a unique constraint's index are not added again.

| Query pattern | Index | Table |
|---|---|---|
| Authenticate a request (hot path) | UK `token_hash` | demo_sessions |
| Expire and delete workspaces | `(status, expires_at)`; sessions `(absolute_expires_at) WHERE revoked_at IS NULL` | demo_workspaces, demo_sessions |
| Supplier list: status filter + name sort | `(ws, status, name)` | suppliers |
| Supplier search by code/name | `LIKE '%q%'` scans the workspace's rows via `(ws, …)`; trigram index **not** added (tiny per-workspace data) | suppliers |
| PO list: status filter, newest first | `(ws, status, order_date DESC)` | purchase_orders |
| POs of a supplier | `(ws, supplier_id)` | purchase_orders |
| Lines of a PO, totals | `(ws, purchase_order_id)` | purchase_order_items |
| Received quantity per PO line | `(ws, purchase_order_item_id) INCLUDE (quantity_received)` (index-only sum) | goods_receipt_items |
| Billed quantity per PO line | `(ws, purchase_order_item_id) INCLUDE (quantity)` | invoice_items |
| Invoice list / status queues | `(ws, status, invoice_date DESC)` | invoices |
| Duplicate lookup (incl. drafts) | `(ws, supplier_id, supplier_invoice_number_normalized)` | invoices |
| Invoices of a PO | `(ws, purchase_order_id)` | invoices |
| Approval queue (oldest first) | `(ws, status, submitted_at)`; assigned queue `(ws, assigned_approver_actor_id) WHERE status = 'PENDING'` | approval_requests |
| Matching history of an invoice | `(ws, invoice_id, run_number DESC)` | matching_runs |
| Exception work queue | `(ws, status, opened_at DESC)`; my open items `(ws, assigned_to_actor_id) WHERE status = 'OPEN'` | ap_exceptions |
| Exception timeline | `(ws, exception_id, occurred_at)` | ap_exception_events |
| Audit timeline / per entity | `(ws, occurred_at DESC)`; `(ws, entity_type, entity_id, occurred_at DESC)` | audit_logs |
| AI quotas | `(workspace_id, created_at)`; global `(created_at)` | ai_usage_records |
| FK support (cascade and parent checks) | `(ws, <fk column>)` on every child | all |

**Write overhead.** Most tables carry 2–4 indexes. Partial indexes (`WHERE status = 'OPEN'`, `… = 'PENDING'`) stay
small because they cover only live work. No full-text, trigram or JSONB GIN indexes are planned: demo data per
workspace is small, and every query is already narrowed by `workspace_id`.

## 5. Concurrency and transactions

**Defaults:** `READ COMMITTED` isolation (PostgreSQL default), one transaction per request (`@Transactional` service
method), no `SERIALIZABLE`. Three tools, chosen per risk:

| Tool | Used for | Failure becomes |
|---|---|---|
| Optimistic `version` (`@Version` + client-sent version) | Editing drafts, supplier edits, exception assignment | `409 VERSION_CONFLICT` |
| Pessimistic row lock (`SELECT … FOR UPDATE`) | Operations that consume shared quantities or decide once | Waits; the second transaction then sees committed data |
| Unique constraint | Final arbiter for races the first two cannot see (new rows) | `409` (mapped from the constraint name) |

**Lock order (deadlock prevention):** always `purchase_orders` row → `invoices` row → `approval_requests` row, in that
order, within one transaction.

| Scenario | Protection |
|---|---|
| **Concurrent invoice creation** | Numbers from the row-locked `workspace_sequences` upsert (never duplicated); invoices otherwise independent |
| **Duplicate invoice race** (two submissions of the same supplier number) | Partial unique index: the second commit fails → `409 DUPLICATE_INVOICE` |
| **Multiple invoices against the same PO and receipts** | Submission locks the PO row, re-runs matching (reads received and billed totals), then commits; a second submission waits and sees the first one's billed quantity |
| **Remaining billable quantity** | `available = Σ received − Σ billed on other invoices in PENDING_APPROVAL/APPROVED/PAYMENT_READY`, computed inside the locked submission |
| **Partial invoicing** | Allowed: several invoices per PO line as long as `available` stays ≥ 0 (BD-4) |
| **Concurrent receipts** (over-receipt race) | Receipt posting locks the PO row, re-sums, inserts, updates PO status in one transaction |
| **Concurrent matching runs** on one invoice | Invoice row locked; `UNIQUE (invoice_id, run_number)` as backstop; runs are immutable inserts |
| **Concurrent approval decisions** | Request row locked, status re-checked (`PENDING`); `UNIQUE (approval_request_id)` makes a second decision impossible → `409` |
| **Invoice edited during approval** | Not possible: only `DRAFT` is editable; `PENDING_APPROVAL` is frozen; revision requires a decision first |
| **Workspace reset during active requests** | Reset creates a *new* workspace and moves the session; requests already running finish on the old workspace (still valid rows); later requests carry the new session. The old workspace is deleted only after the grace period |
| **Cleanup while a request runs** | Cleanup deletes only workspaces expired for more than the grace period, whose sessions are already invalid; it runs under an advisory lock |

**Payment-ready:** an approved invoice moves to `PAYMENT_READY` with a status check under the invoice row lock; no
payment table exists.

## 6. Immutability: what the database can and cannot guarantee

- Triggers reject `UPDATE` on `audit_logs`, `approval_decisions` and `ap_exception_events`; matching tables have no
  update code path.
- **Limits:** the application role owns the tables, so it could in principle `DROP` a trigger or `DELETE` rows.
  Deletion is required for workspace cleanup, and `TRUNCATE` bypasses row triggers. True tamper-evidence would
  need a separate, more restricted role (`REVOKE UPDATE, DELETE` from the app role; cleanup through a `SECURITY
  DEFINER` function), WORM storage or hash chaining. These are documented as production upgrades
  ([database-decisions.md D-J2](database-decisions.md#2-decisions)), not MVP scope.
- **Reset behaviour:** the old workspace's audit is discarded with that workspace after the grace period; the new
  workspace's audit records the reset (security-design §9).
