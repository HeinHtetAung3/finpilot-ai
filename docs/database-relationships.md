# FinPilot AI — Database Relationships

Foreign keys, cardinalities and referential actions for the complete design. Columns:
[database-data-dictionary.md](database-data-dictionary.md). Overview and ERDs: [database-design.md](database-design.md).

## 1. How workspace-safe relationships work

**Pattern.** Every workspace-owned parent exposes `UNIQUE (workspace_id, id)`. A child stores `workspace_id` too and
references the parent with **both** columns:

```sql
-- parent
CONSTRAINT uk_suppliers_workspace_id UNIQUE (workspace_id, id)
-- child
CONSTRAINT fk_purchase_orders_supplier
    FOREIGN KEY (workspace_id, supplier_id) REFERENCES suppliers (workspace_id, id)
```

A row of workspace B can therefore only point at a supplier whose `workspace_id` is also B. A bug that passes a
foreign id fails with a constraint violation instead of silently linking two visitors' data.

**"Same parent" pattern.** Where a row references two things that must agree, the shared column is part of both
keys:

```sql
-- the receipt line's PO must be the receipt's PO, and the PO line must belong to that PO
FOREIGN KEY (workspace_id, goods_receipt_id, purchase_order_id)
    REFERENCES goods_receipts (workspace_id, id, purchase_order_id),
FOREIGN KEY (workspace_id, purchase_order_id, purchase_order_item_id)
    REFERENCES purchase_order_items (workspace_id, purchase_order_id, id)
```

**Column order.** Composite keys start with `workspace_id` because almost every query filters by workspace first
(`WHERE workspace_id = ? AND …`). The supporting index for each FK has the same leading columns, which serves both the
FK check on parent deletes/updates and the "children of X in my workspace" queries. PostgreSQL does not create FK
indexes automatically — `SchemaIsolationIT` checks that each workspace-owned table has one starting with
`workspace_id`.

**Referential actions.**

| FK kind | Action | Why |
|---|---|---|
| Any table → `demo_workspaces(id)` | `ON DELETE CASCADE` | Deleting an expired workspace removes all its rows in one statement |
| `ai_usage_records` → `demo_workspaces` | `ON DELETE SET NULL` | Cost history must outlive resets (global budget) |
| Between workspace-owned tables | default `NO ACTION` (**not** `RESTRICT`) | Checked at end of statement, so the workspace cascade can delete siblings in any order; outside a cascade it still blocks orphaning (e.g. you cannot delete a PO line that a receipt references) |
| Matching snapshots → live lines | `ON DELETE SET NULL (column)` | A draft invoice may drop a line; the historical run keeps its `invoice_line_number` snapshot |
| → global reference tables (`demo_seed_versions`, `matching_rule_versions`) | `NO ACTION` | Catalogue rows are never deleted while referenced |

**Delete policy in the application:** nothing financial is hard-deleted. Only *drafts* (PO, invoice) can be
discarded; their lines go with them via JPA cascade. Everything else changes status. Physical deletion happens
only through the workspace cleanup cascade.

## 2. Relationship catalogue

Cardinality notation: parent `1` — child `0..*` (optional many), `1..*` (at least one, enforced by the application),
`0..1`. "Composite" = includes `workspace_id`.

### Module A/B — workspaces, identities, sessions

| Child.column(s) | Parent | Cardinality | Composite | On delete | Purpose |
|---|---|---|---|---|---|
| demo_workspaces.seed_version | demo_seed_versions.seed_version | 1 — 0..* | — | NO ACTION | *Proposed*: which data set |
| demo_actors.workspace_id | demo_workspaces.id | 1 — 1..* (3 seeded) | — | CASCADE | Identities of a workspace |
| demo_actor_roles.(workspace_id, actor_id) | demo_actors.(workspace_id, id) | 1 — 1..* | ✅ | NO ACTION (cascade via workspace) | Roles of an identity (many roles per actor; the actor–role relation is many-to-many resolved by this table with a fixed role set) |
| demo_sessions.(workspace_id, active_actor_id) | demo_actors | 1 — 0..* | ✅ | NO ACTION | Session acts as one identity |
| demo_sessions.workspace_id | demo_workspaces | 1 — 0..* | — | CASCADE | Sessions of a workspace (moves on reset) |
| workspace_sequences.workspace_id | demo_workspaces | 1 — 0..3 | — | CASCADE | Number series |
| idempotency_keys.workspace_id | demo_workspaces | 1 — 0..* | — | CASCADE | Retry keys |

### Module C–E — suppliers, purchase orders, receipts

| Child.column(s) | Parent | Cardinality | Composite | On delete | Purpose |
|---|---|---|---|---|---|
| suppliers.workspace_id | demo_workspaces | 1 — 0..* | — | CASCADE | — |
| suppliers.(ws, created_by/updated_by_actor_id) | demo_actors | 0..1 — 0..* | ✅ | NO ACTION | Who created/changed |
| purchase_orders.(ws, supplier_id) | suppliers | 1 — 0..* | ✅ | NO ACTION | Vendor (supplier never deleted) |
| purchase_orders.(ws, issued_by / std-audit actors) | demo_actors | 0..1 — 0..* | ✅ | NO ACTION | Actor identity |
| purchase_order_items.(ws, purchase_order_id) | purchase_orders | 1 — 1..* | ✅ | NO ACTION (JPA cascade for draft discard) | Lines |
| goods_receipts.(ws, purchase_order_id) | purchase_orders | 1 — 0..* | ✅ | NO ACTION | Multiple receipts per PO |
| goods_receipt_items.(ws, goods_receipt_id, purchase_order_id) | goods_receipts.(ws, id, purchase_order_id) | 1 — 1..* | ✅ same-parent | NO ACTION | Lines of a receipt |
| goods_receipt_items.(ws, purchase_order_id, purchase_order_item_id) | purchase_order_items.(ws, purchase_order_id, id) | 1 — 0..* | ✅ same-parent | NO ACTION | Which PO line was received; **cannot** be a line of another PO or workspace |

### Module F — invoices

| Child.column(s) | Parent | Cardinality | Composite | On delete | Purpose |
|---|---|---|---|---|---|
| invoices.(ws, supplier_id) | suppliers | 1 — 0..* | ✅ | NO ACTION | Billing supplier |
| invoices.(ws, purchase_order_id) | purchase_orders | 0..1 — 0..* | ✅ | NO ACTION | Matched PO (optional in draft; many invoices per PO = partial invoicing) |
| invoice_items.(ws, invoice_id) | invoices | 1 — 1..* | ✅ | NO ACTION (JPA cascade for draft discard) | Lines |
| invoice_items.(ws, purchase_order_item_id) | purchase_order_items | 0..1 — 0..* | ✅ | NO ACTION | Billed PO line. That the PO line belongs to *the invoice's* PO is checked by matching (`LINE_NOT_FOUND`), see D-F2 |
| invoice_documents.(ws, invoice_id) | invoices | 1 — 0..3 | ✅ | NO ACTION | Attachments |

**Invoice ⇄ PO lines** is the many-to-many at the heart of three-way matching: one invoice line bills one PO line;
one PO line can be billed by many invoice lines across invoices (partial invoicing). `invoice_items` is the
resolving table; the quantity it carries is what "billed" means.

### Module G — matching

| Child.column(s) | Parent | Cardinality | Composite | On delete | Purpose |
|---|---|---|---|---|---|
| matching_runs.(ws, invoice_id) | invoices | 1 — 0..* | ✅ | NO ACTION | Run history per invoice |
| matching_runs.rule_version | matching_rule_versions | 1 — 0..* | — (global) | NO ACTION | Rules applied |
| matching_runs.(ws, initiated_by_actor_id) | demo_actors | 0..1 — 0..* | ✅ | NO ACTION | Initiator (NULL = SYSTEM) |
| matching_line_results.(ws, matching_run_id) | matching_runs | 1 — 1..* | ✅ | NO ACTION | One result per invoice line |
| matching_line_results.(ws, invoice_item_id) | invoice_items | 0..1 — 0..* | ✅ | **SET NULL (invoice_item_id)** | Live link while the line exists |
| matching_line_results.(ws, purchase_order_item_id) | purchase_order_items | 0..1 — 0..* | ✅ | **SET NULL (purchase_order_item_id)** | Matched PO line |
| matching_discrepancies.(ws, matching_run_id) | matching_runs | 1 — 0..* | ✅ | NO ACTION | Findings |
| matching_discrepancies.(ws, matching_line_result_id) | matching_line_results | 0..1 — 0..* | ✅ | NO ACTION | Finding about a line |

### Module H — exceptions

| Child.column(s) | Parent | Cardinality | Composite | On delete | Purpose |
|---|---|---|---|---|---|
| ap_exceptions.(ws, invoice_id) | invoices | 1 — 0..* | ✅ | NO ACTION | Exceptions of an invoice |
| ap_exceptions.(ws, opened_by_run_id / last_seen_run_id / resolved_by_run_id) | matching_runs | 1 / 1 / 0..1 — 0..* | ✅ | NO ACTION | Detection and resolution evidence |
| ap_exceptions.(ws, previous_exception_id) | ap_exceptions | 0..1 — 0..1 | ✅ (self) | NO ACTION | Recurrence chain |
| ap_exceptions.(ws, assigned_to_actor_id) | demo_actors | 0..1 — 0..* | ✅ | NO ACTION | Investigator |
| ap_exception_events.(ws, exception_id) | ap_exceptions | 1 — 1..* | ✅ | NO ACTION | Timeline |
| ap_exception_events.(ws, actor_id / assigned_to_actor_id) | demo_actors | 0..1 — 0..* | ✅ | NO ACTION | — |
| ap_exception_events.(ws, matching_run_id) | matching_runs | 0..1 — 0..* | ✅ | NO ACTION | — |

Exceptions are derived from discrepancies but are **not** FK-bound to one discrepancy row: an exception lives across
many runs (opened by one, re-seen by later ones, cleared by another), identified by `(invoice, code, line)`.

### Module I — approvals

| Child.column(s) | Parent | Cardinality | Composite | On delete | Purpose |
|---|---|---|---|---|---|
| approval_requests.(ws, invoice_id) | invoices | 1 — 0..* (one per revision, max one pending) | ✅ | NO ACTION | Submissions |
| approval_requests.(ws, matching_run_id) | matching_runs | 1 — 0..1 | ✅ | NO ACTION | Evidence |
| approval_requests.(ws, submitted_by_actor_id / assigned_approver_actor_id) | demo_actors | 1 / 0..1 — 0..* | ✅ | NO ACTION | Maker / routing |
| approval_decisions.(ws, approval_request_id, submitted_by_actor_id) | approval_requests.(ws, id, submitted_by_actor_id) | 1 — **0..1** (UK on request id) | ✅ same-parent | NO ACTION | One decision; copied submitter proven correct |
| approval_decisions.(ws, decided_by_actor_id) | demo_actors | 1 — 0..* | ✅ | NO ACTION | Checker |

This is the database's **one-to-one(-optional)** relationship: `approval_requests 1 — 0..1 approval_decisions`.

### Module J–L — audit and AI

| Child.column(s) | Parent | Cardinality | Composite | On delete | Purpose |
|---|---|---|---|---|---|
| audit_logs.workspace_id | demo_workspaces | 1 — 0..* | — | CASCADE | Trail of a workspace |
| audit_logs.(ws, actor_id) | demo_actors | 0..1 — 0..* | ✅ | NO ACTION | Actor (snapshot columns keep the name) |
| audit_logs.entity_id | *(any)* | — | — | no FK | Polymorphic reference; entity may be a discarded draft |
| ai_extraction_runs.(ws, extraction_document_id) | ai_extraction_documents | 1 — 0..* | ✅ | CASCADE | Source |
| ai_extraction_runs.(ws, invoice_id) | invoices | 0..1 — 0..1 | ✅ | SET NULL (invoice_id) | Draft created after review |
| ai_extracted_fields.(ws, extraction_run_id) | ai_extraction_runs | 1 — 0..* | ✅ | CASCADE | Fields |
| ai_usage_records.workspace_id | demo_workspaces | 0..1 — 0..* | — | **SET NULL** | Survives deletion |
| ai_conversations.(ws, actor_id) *(optional)* | demo_actors | 1 — 0..* | ✅ | NO ACTION | — |
| ai_messages.(ws, conversation_id) *(optional)* | ai_conversations | 1 — 0..* | ✅ | NO ACTION | — |

## 3. Relationships that need a composite key with `workspace_id`

All of them except:
- children → `demo_workspaces` (the workspace *is* the key);
- → global reference tables (`demo_seed_versions`, `matching_rule_versions`);
- `ai_usage_records.workspace_id` (nullable by design);
- `audit_logs.entity_id` (polymorphic, no FK).

Every other FK between workspace-owned tables — **51 in the core design (53 with the optional assistant tables)** — includes `workspace_id`.
`SchemaIsolationIT` verifies this rule for every table automatically, using PostgreSQL's catalog.

## 4. Relationship to `demo_workspaces`

| Group | Tables | Link |
|---|---|---|
| Owned, cascaded | all workspace-owned tables (23 core, 25 with the optional assistant tables) | `workspace_id NOT NULL` → `ON DELETE CASCADE` |
| References workspace without ownership | `ai_usage_records` | nullable, `SET NULL` |
| Referenced by the workspace | `demo_seed_versions` | `demo_workspaces.seed_version` → catalogue |
| Independent | `matching_rule_versions`, `flyway_schema_history` | none |

Workspace reset creates a **new** workspace and moves the session to it (security-design §9); the old workspace is
deleted later by the cleanup job through these cascades.
