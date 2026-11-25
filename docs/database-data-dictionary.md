# FinPilot AI — Database Data Dictionary

Every table and column of the complete design. **Implemented** tables are documented exactly as they exist in
Flyway V1–V4; **proposed** tables are design only. Overview: [database-design.md](database-design.md) ·
foreign keys: [database-relationships.md](database-relationships.md) · rules and indexes:
[database-constraints.md](database-constraints.md).

**Legend:** **PK** primary key · **FK→** foreign key (composite where shown) · **UK** unique · **CK** check ·
NN = `NOT NULL` · "ws" = `workspace_id`.

**Common column groups** (used below to keep the tables readable):

| Group | Columns | Notes |
|---|---|---|
| *ws-owned* | `workspace_id uuid NN` FK→ `demo_workspaces(id)` **ON DELETE CASCADE** | Present on every workspace-owned table; first column of its main indexes |
| *std-audit* | `created_at timestamptz NN`, `created_by_actor_id uuid NULL`, `updated_at timestamptz NN`, `updated_by_actor_id uuid NULL` | Actor FKs are composite `(workspace_id, actor_id)` → `demo_actors(workspace_id, id)`; NULL actor = SYSTEM (seed, cleanup) |
| *version* | `version bigint NN DEFAULT 0` CK `≥ 0` | JPA `@Version` optimistic lock on editable aggregates |
| *money* | amounts `numeric(19,2)`, unit prices `numeric(19,4)`, quantities `numeric(12,3)`, currency `varchar(3)` CK `IN ('USD','EUR','GBP')` | `varchar(3)` instead of `char(3)` (no blank padding; exact Hibernate validation) |

---

## Module A — Demo workspace management

### `demo_seed_versions` — *implemented (V6)* (global reference, not workspace-owned)
Catalogue of synthetic data sets; each workspace records which one it started from.

| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| seed_version | integer | NN | — | **PK**; CK `> 0` | Version number referenced by workspaces |
| description | varchar(300) | NN | — | — | What the data set contains |
| introduced_in | varchar(40) | NN | — | — | Phase/migration that introduced it (e.g. `Phase 5`) |
| created_at | timestamptz | NN | `now()` | — | When the catalogue row was added |

Rows are inserted **by migrations** (1, 2, 3 back-filled; one row per later bump). Added FK on the existing table:
`demo_workspaces(seed_version)` → `demo_seed_versions(seed_version)` (new migration; V1 untouched).

### `demo_workspaces` — *implemented (V1)*
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK** | Tenant root of one visitor's demo |
| seed_version | integer | NN | — | CK `> 0`; *proposed* FK→ `demo_seed_versions` | Data set used to seed it |
| status | varchar(20) | NN | — | CK `IN ('ACTIVE','EXPIRED')` | Lifecycle |
| created_at | timestamptz | NN | `now()` | — | Creation |
| expires_at | timestamptz | NN | — | CK `expires_at > created_at` | End of the demo (= session absolute expiry) |

Indexes: `(status, expires_at)` — cleanup job.

### `demo_actors` — *implemented (V2)*
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK**; UK `(workspace_id, id)` | Identity |
| *ws-owned* | | | | | |
| actor_key | varchar(30) | NN | — | CK `IN ('CLERK','APPROVER','MANAGER')`; UK `(workspace_id, actor_key)` | Stable slot (kept across reset) |
| display_name | varchar(80) | NN | — | — | Fictional name |
| title | varchar(80) | NN | — | — | Job title |
| created_at | timestamptz | NN | `now()` | — | — |

### `demo_actor_roles` — *implemented (V2)*
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| actor_id | uuid | NN | — | **PK** part; FK→ `(workspace_id, actor_id)` → `demo_actors` | Identity |
| role | varchar(20) | NN | — | **PK** part; CK `IN ('AP_CLERK','APPROVER')` | Granted role |
| *ws-owned* | | | | | |

Indexes: `(workspace_id, actor_id)`.

### `demo_sessions` — *implemented (V2)*
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK** | Internal id (never sent to browsers) |
| *ws-owned* | | | | | Moves to the new workspace on reset |
| active_actor_id | uuid | NN | — | FK→ `(workspace_id, active_actor_id)` → `demo_actors` | Current identity |
| token_hash | bytea | NN | — | **UK**; CK `octet_length = 32` | SHA-256 of the opaque token (raw token never stored) |
| created_at | timestamptz | NN | — | — | — |
| last_seen_at | timestamptz | NN | — | — | Sliding idle timeout (written ≤ 1/min) |
| absolute_expires_at | timestamptz | NN | — | CK `> created_at` | Hard expiry |
| revoked_at | timestamptz | NULL | — | CK `(revoked_at IS NULL) = (revoke_reason IS NULL)` | Revocation |
| revoke_reason | varchar(30) | NULL | — | CK `IN ('ENDED_BY_USER','REPLACED','WORKSPACE_EXPIRED')` | Why it ended |

Indexes: `(workspace_id, active_actor_id)`; `(absolute_expires_at) WHERE revoked_at IS NULL`.

### `workspace_sequences` — *implemented (V3)*
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| workspace_id | uuid | NN | — | **PK** part; FK CASCADE | — |
| sequence_name | varchar(30) | NN | — | **PK** part; CK `IN ('PURCHASE_ORDER','GOODS_RECEIPT','INVOICE')` | Document series |
| next_value | bigint | NN | — | CK `> 0` | Next number (atomic upsert) |

### `idempotency_keys` — *implemented (V3)*
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| workspace_id | uuid | NN | — | **PK** part; FK CASCADE | — |
| idempotency_key | varchar(64) | NN | — | **PK** part; CK `~ '^[A-Za-z0-9_-]{8,64}$'` | Client retry key |
| request_hash | bytea | NN | — | CK `octet_length = 32` | SHA-256 of method + path + body |
| response_status | integer | NULL | — | — | Stored response |
| response_body | jsonb | NULL | — | — | Stored response |
| created_at | timestamptz | NN | `now()` | — | 24 h retention |

Indexes: `(created_at)`.

---

## Module B — Users, roles & permissions

No additional tables. Identities and roles are `demo_actors` / `demo_actor_roles`; **permissions are code**
(`Roles.AP_CLERK`, `Roles.APPROVER` with `@PreAuthorize`). Actor identity is persisted on business rows through
*std-audit* columns and dedicated columns (`issued_by_actor_id`, `submitted_by_actor_id`, `decided_by_actor_id`, …).
Rationale and upgrade path: [database-decisions.md D-B1](database-decisions.md#2-decisions).

---

## Module C — Suppliers

### `suppliers` — *implemented (V4)*
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK**; UK `(workspace_id, id)` | Supplier |
| *ws-owned* | | | | | |
| supplier_code | varchar(20) | NN | — | CK `~ '^[A-Z0-9-]{3,20}$'`; UK `(workspace_id, supplier_code)` | Business key (immutable) |
| name | varchar(200) | NN | — | CK trimmed, length ≥ 2 | Legal/trading name |
| contact_name | varchar(120) | NULL | — | — | — |
| contact_email | varchar(254) | NULL | — | CK basic e-mail shape; reserved example domains enforced in the API | Synthetic contact |
| default_currency | varchar(3) | NN | — | *money* currency CK | Proposal for new POs |
| payment_terms_days | integer | NN | — | CK `BETWEEN 0 AND 180` | Terms |
| status | varchar(20) | NN | — | CK `IN ('ACTIVE','INACTIVE')` | Lifecycle (no hard delete) |
| deactivated_at | timestamptz | NULL | — | CK `(status = 'INACTIVE') = (deactivated_at IS NOT NULL)` | — |
| *version* | | | | | |
| *std-audit* | | | | | |

Indexes: `(workspace_id, status, name)`; `(workspace_id, created_by_actor_id)`; `(workspace_id, updated_by_actor_id)`.

---

## Module D — Purchase orders *(implemented: V5)*

### `purchase_orders`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK**; UK `(workspace_id, id)` | Order |
| *ws-owned* | | | | | |
| po_number | varchar(20) | NN | — | CK `~ '^PO-[0-9]{6,}$'`; UK `(workspace_id, po_number)` | Business key |
| supplier_id | uuid | NN | — | FK→ `(ws, supplier_id)` → `suppliers` | Vendor |
| currency | varchar(3) | NN | — | *money* CK | One currency per order |
| order_date | date | NN | — | — | Business date |
| expected_delivery_date | date | NULL | — | CK `≥ order_date` | — |
| status | varchar(20) | NN | — | CK `IN ('DRAFT','ISSUED','PARTIALLY_RECEIVED','RECEIVED','CLOSED','CANCELLED')` | Lifecycle; `CLOSED` = short close (D-D2, approved) |
| notes | varchar(1000) | NULL | — | — | — |
| issued_at / issued_by_actor_id | timestamptz / uuid | NULL | — | CK `(status = 'DRAFT') = (issued_at IS NULL)` | Freeze point |
| cancelled_at / cancel_reason | timestamptz / varchar(500) | NULL | — | CK cancelled ⇔ both set; reason ≥ 10 chars | WF-12 |
| closed_at / close_reason | timestamptz / varchar(500) | NULL | — | CK closed ⇔ both set; reason ≥ 10 chars | Short close (D-D2) |
| *version* | | | | | |
| *std-audit* | | | | | |

Totals are **not stored** (derived from lines). Indexes: `(ws, status, order_date DESC)`; `(ws, supplier_id)`;
FK indexes on actor columns.

### `purchase_order_items`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK**; UK `(ws, id)`; UK `(ws, purchase_order_id, id)` | Line (the second UK backs "same-parent" FKs) |
| *ws-owned* | | | | | |
| purchase_order_id | uuid | NN | — | FK→ `(ws, purchase_order_id)` → `purchase_orders` | Parent |
| line_number | integer | NN | — | CK `> 0`; UK `(purchase_order_id, line_number)` | Sequencing |
| item_code | varchar(40) | NULL | — | — | Catalogue code |
| description | varchar(300) | NN | — | CK not blank | — |
| quantity | numeric(12,3) | NN | — | CK `> 0` | Ordered |
| unit_of_measure | varchar(10) | NN | — | — | `EA`, `BOX`, `HR`… |
| unit_price | numeric(19,4) | NN | — | CK `≥ 0` | Net of tax (BD-2) |
| line_amount | numeric(19,2) | NN | — | CK `= round(quantity * unit_price, 2)` | Server-computed, DB-verified |

Indexes: `(ws, purchase_order_id)`. No tax columns: PO prices are net of tax (BD-2; D-D3).

---

## Module E — Goods receipts *(implemented: V7)*

### `goods_receipts`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK**; UK `(ws, id)`; UK `(ws, id, purchase_order_id)` | Delivery (second UK backs the same-parent FK) |
| *ws-owned* | | | | | |
| purchase_order_id | uuid | NN | — | FK→ `(ws, purchase_order_id)` → `purchase_orders` | Order received against |
| receipt_number | varchar(20) | NN | — | CK `~ '^GR-[0-9]{6,}$'`; UK `(ws, receipt_number)` | Business key |
| received_date | date | NN | — | — | Delivery date |
| notes | varchar(1000) | NULL | — | — | — |
| created_at / created_by_actor_id | timestamptz / uuid | NN / NULL | — | actor FK composite | Immutable record (no update columns) |

Indexes: `(ws, purchase_order_id)`; `(ws, received_date DESC)`.

### `goods_receipt_items`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK** | — |
| *ws-owned* | | | | | |
| goods_receipt_id | uuid | NN | — | FK `(ws, goods_receipt_id, purchase_order_id)` → `goods_receipts(ws, id, purchase_order_id)` | Parent receipt |
| purchase_order_id | uuid | NN | — | part of both composite FKs | **Intentional copy** so the database can prove line and receipt share one PO |
| purchase_order_item_id | uuid | NN | — | FK `(ws, purchase_order_id, purchase_order_item_id)` → `purchase_order_items(ws, purchase_order_id, id)`; UK `(goods_receipt_id, purchase_order_item_id)` | Line received |
| quantity_received | numeric(12,3) | NN | — | CK `> 0` | Partial deliveries allowed |

Indexes: `(ws, purchase_order_item_id) INCLUDE (quantity_received)` — cumulative received per line.

---

## Module F — Invoices *(implemented: V8; document endpoints follow in Phase 6 slice 3)*

### `invoices`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK**; UK `(ws, id)` | Invoice |
| *ws-owned* | | | | | |
| reference | varchar(20) | NN | — | CK `~ '^AP-[0-9]{6,}$'`; UK `(ws, reference)` | Internal number |
| supplier_id | uuid | NN | — | FK→ `(ws, supplier_id)` → `suppliers` | Billing supplier |
| purchase_order_id | uuid | NULL | — | FK→ `(ws, purchase_order_id)` → `purchase_orders` | NULL allowed in drafts → `PO_NOT_FOUND` at matching (D-F1) |
| supplier_invoice_number | varchar(50) | NN | — | CK not blank | As printed |
| supplier_invoice_number_normalized | varchar(50) | NN | — | CK `~ '^[A-Z0-9]{1,50}$'` | Uppercase alphanumerics, for duplicates (BD-13) |
| invoice_date | date | NN | — | — | — |
| due_date | date | NULL | — | CK `≥ invoice_date` | — |
| currency | varchar(3) | NN | — | *money* CK | — |
| subtotal_amount / tax_amount / total_amount | numeric(19,2) | NN | — | CK each `≥ 0` | **Stated by the supplier** (source-document facts; matching checks them, rule M9) |
| status | varchar(20) | NN | — | CK `IN ('DRAFT','PENDING_APPROVAL','APPROVED','REJECTED','PAYMENT_READY')` | Workflow |
| match_status | varchar(20) | NN | `'NOT_RUN'` | CK `IN ('NOT_RUN','MATCHED','EXCEPTION','OUTDATED')` | Latest deterministic check (cached result of the latest run; D-G2) |
| source | varchar(20) | NN | `'MANUAL'` | CK `IN ('MANUAL','AI_EXTRACTION')` | How the draft was created |
| revision | integer | NN | `1` | CK `≥ 1` | +1 on each revise after rejection |
| notes | varchar(1000) | NULL | — | — | Clerk's internal note |
| payment_ready_at / payment_ready_by_actor_id | timestamptz / uuid | NULL | — | CK `(status = 'PAYMENT_READY') = (payment_ready_at IS NOT NULL)` | Status only, no payment |
| *version* | | | | | |
| *std-audit* | | | | | |

Indexes: partial **UK** `(ws, supplier_id, supplier_invoice_number_normalized) WHERE status IN ('PENDING_APPROVAL','APPROVED','PAYMENT_READY')`;
`(ws, supplier_id, supplier_invoice_number_normalized)` (non-unique: duplicate lookup incl. drafts);
`(ws, status, invoice_date DESC)`; `(ws, purchase_order_id)`.

### `invoice_items`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK**; UK `(ws, id)` | Line |
| *ws-owned* | | | | | |
| invoice_id | uuid | NN | — | FK→ `(ws, invoice_id)` → `invoices` | Parent |
| line_number | integer | NN | — | CK `> 0`; UK `(invoice_id, line_number)` | Sequencing |
| purchase_order_item_id | uuid | NULL | — | FK→ `(ws, purchase_order_item_id)` → `purchase_order_items` | Line being billed (NULL → `LINE_NOT_FOUND`) |
| description | varchar(300) | NN | — | CK not blank | — |
| quantity | numeric(12,3) | NN | — | CK `> 0` | Billed |
| unit_price | numeric(19,4) | NN | — | CK `≥ 0` | Billed price |
| line_amount | numeric(19,2) | NN | — | CK `= round(quantity * unit_price, 2)` | Server-computed |

Indexes: `(ws, invoice_id)`; `(ws, purchase_order_item_id) INCLUDE (quantity)` — billed quantity per PO line.

### `invoice_documents`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK**; UK `(ws, id)` | Uploaded file metadata (no content in the DB) |
| *ws-owned* | | | | | |
| invoice_id | uuid | NN | — | FK→ `(ws, invoice_id)` → `invoices` | Owner |
| storage_key | varchar(200) | NN | — | **UK** | Random object key (never from the filename) |
| original_filename | varchar(255) | NN | — | — | Sanitised, display only |
| media_type | varchar(50) | NN | — | CK `IN ('application/pdf','image/png','image/jpeg')` | Verified by magic bytes |
| size_bytes | bigint | NN | — | CK `BETWEEN 1 AND 5242880` | ≤ 5 MB (BD-11) |
| sha256 | bytea | NN | — | CK `octet_length = 32` | Integrity / duplicate upload detection |
| uploaded_at / uploaded_by_actor_id | timestamptz / uuid | NN / NULL | — | actor FK | — |

Indexes: `(ws, invoice_id)`. Max 3 per invoice is an application rule (aggregate).

---

## Module G — Three-way matching *(implemented: V9)*

Implementation notes (V9): `matching_runs` cascade with their **draft** invoice (a discarded draft's runs mean nothing);
line results also snapshot `purchase_order_line_number`; discrepancies carry `finding_number` (rule order within the run,
UK per run) and `purchase_order_line_number`; runs, discrepancies and the snapshot columns of line results reject updates
(`reject_update()`), while the two live-link columns may still be cleared by `ON DELETE SET NULL`.

### `matching_rule_versions` (global reference, not workspace-owned)
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| rule_version | integer | NN | — | **PK**; CK `> 0` | Version of the deterministic rule set |
| description | varchar(300) | NN | — | — | What changed |
| price_tolerance_percent | numeric(5,2) | NN | `0` | CK `BETWEEN 0 AND 100` | Default tolerance of this version (BD-5: 0 %) |
| is_current | boolean | NN | `false` | partial UK `(is_current) WHERE is_current` | Exactly one version in use |
| introduced_at | timestamptz | NN | `now()` | — | — |

Rows inserted by migrations (version 1 with the M1–M10 rules).

### `matching_runs`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK**; UK `(ws, id)` | One matching attempt (immutable) |
| *ws-owned* | | | | | |
| invoice_id | uuid | NN | — | FK→ `(ws, invoice_id)` → `invoices` | Checked invoice |
| run_number | integer | NN | — | CK `> 0`; UK `(invoice_id, run_number)` | 1, 2, 3… per invoice |
| rule_version | integer | NN | — | FK→ `matching_rule_versions` | Rules applied |
| price_tolerance_percent | numeric(5,2) | NN | — | CK `≥ 0` | **Snapshot** of the tolerance applied (BD-18) |
| invoice_revision / invoice_version | integer / bigint | NN | — | — | Exact invoice state checked |
| trigger | varchar(20) | NN | — | CK `IN ('MANUAL','SUBMIT')` | Why it ran |
| outcome | varchar(20) | NN | — | CK `IN ('MATCHED','EXCEPTION')` | Result |
| checked_at | timestamptz | NN | — | — | When |
| initiated_by_actor_id | uuid | NULL | — | actor FK composite | Who (NULL = SYSTEM) |

Indexes: `(ws, invoice_id, run_number DESC)`.

### `matching_line_results`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK**; UK `(ws, id)` | Per-line comparison snapshot |
| *ws-owned* | | | | | |
| matching_run_id | uuid | NN | — | FK→ `(ws, matching_run_id)` → `matching_runs` | Parent run |
| invoice_line_number | integer | NN | — | CK `> 0`; UK `(matching_run_id, invoice_line_number)` | Stable reference to the line (snapshot) |
| invoice_item_id | uuid | NULL | — | FK→ `(ws, invoice_item_id)` → `invoice_items` **ON DELETE SET NULL (invoice_item_id)** | Live link while the line exists (drafts may remove lines) |
| purchase_order_item_id | uuid | NULL | — | FK→ `(ws, …)` → `purchase_order_items` **ON DELETE SET NULL (purchase_order_item_id)** | Matched PO line, if any |
| invoiced_quantity / invoice_unit_price | numeric(12,3) / numeric(19,4) | NN | — | — | Invoice side |
| ordered_quantity / po_unit_price | numeric(12,3) / numeric(19,4) | NULL | — | — | PO side |
| received_quantity / previously_billed_quantity / available_quantity | numeric(12,3) | NULL | — | — | Receipt side; available = received − billed elsewhere |
| outcome | varchar(20) | NN | — | CK `IN ('MATCHED','DISCREPANCY')` | Line result |

Indexes: covered by the UK `(matching_run_id, invoice_line_number)` plus `(ws, matching_run_id)`.

### `matching_discrepancies`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK** | One finding |
| *ws-owned* | | | | | |
| matching_run_id | uuid | NN | — | FK→ `(ws, matching_run_id)` → `matching_runs` | Run |
| matching_line_result_id | uuid | NULL | — | FK→ `(ws, …)` → `matching_line_results` | Line (NULL = header-level) |
| code | varchar(40) | NN | — | CK `IN ('PO_NOT_FOUND','PO_NOT_ISSUED','SUPPLIER_MISMATCH','CURRENCY_MISMATCH','LINE_NOT_FOUND','MISSING_GOODS_RECEIPT','QUANTITY_EXCEEDS_RECEIPTS','UNIT_PRICE_MISMATCH','TOTAL_MISMATCH','DUPLICATE_INVOICE')` | Reason code |
| severity | varchar(10) | NN | — | CK `IN ('BLOCKING','WARNING')` | All MVP codes are blocking |
| invoice_line_number | integer | NULL | — | CK `> 0` | Snapshot (NULL = header) |
| expected_value / actual_value | varchar(100) | NULL | — | — | Human-readable values (e.g. `6.000` vs `10.000`) |
| tolerance_percent | numeric(5,2) | NULL | — | — | Tolerance relevant to this finding |
| message | varchar(300) | NN | — | — | Explanation |

Indexes: `(ws, matching_run_id)`.

---

## Module H — Exceptions *(implemented: V10)*

Implementation notes (V10): exceptions also hold the latest explanation (`purchase_order_line_number`, `expected_value`,
`actual_value`, `message`), refreshed by every run that still finds the issue, so the queue needs no read of the matching
module; exceptions, their run references, the recurrence link and the events cascade with their draft or workspace (the
one delete stays valid whichever cascade path PostgreSQL follows first). No assign endpoint yet (column and event type exist).

### `ap_exceptions`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK**; UK `(ws, id)` | A blocking issue on an invoice |
| *ws-owned* | | | | | |
| invoice_id | uuid | NN | — | FK→ `(ws, invoice_id)` → `invoices` | Affected invoice |
| code | varchar(40) | NN | — | same CK as discrepancy codes | Reason |
| severity | varchar(10) | NN | — | CK `IN ('BLOCKING','WARNING')` | `BLOCKING` blocks submit/approve |
| invoice_line_number | integer | NULL | — | CK `> 0` | Line (NULL = header) |
| status | varchar(20) | NN | `'OPEN'` | CK `IN ('OPEN','RESOLVED')` | Lifecycle (no `WAIVED` — BD-6) |
| assigned_to_actor_id | uuid | NULL | — | actor FK | Investigator |
| opened_by_run_id / last_seen_run_id | uuid | NN | — | FK→ `(ws, …)` → `matching_runs` | Detection history |
| resolved_by_run_id | uuid | NULL | — | FK→ `matching_runs` | Run that no longer found it |
| previous_exception_id | uuid | NULL | — | FK→ `(ws, …)` → `ap_exceptions` | Recurrence after an earlier resolution |
| opened_at / resolved_at | timestamptz | NN / NULL | — | CK `(status = 'RESOLVED') = (resolved_at IS NOT NULL AND resolved_by_run_id IS NOT NULL)` | — |
| resolution_type | varchar(30) | NULL | — | CK `IN ('DATA_CORRECTED')`; set ⇔ resolved | Only automatic resolution in MVP |
| *version* | | | | | Assignment edits |

Indexes: partial **UK** `NULLS NOT DISTINCT (invoice_id, code, invoice_line_number) WHERE status = 'OPEN'`;
`(ws, status, opened_at DESC)`; `(ws, invoice_id)`; `(ws, assigned_to_actor_id) WHERE status = 'OPEN'`.

### `ap_exception_events` (append-only)
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK** | Event |
| *ws-owned* | | | | | |
| exception_id | uuid | NN | — | FK→ `(ws, exception_id)` → `ap_exceptions` | — |
| event_type | varchar(20) | NN | — | CK `IN ('OPENED','NOTE_ADDED','ASSIGNED','RESOLVED')` | — |
| actor_id | uuid | NULL | — | actor FK | NULL = SYSTEM (matching) |
| note | varchar(1000) | NULL | — | CK `event_type <> 'NOTE_ADDED' OR char_length(btrim(note)) >= 3` | Investigation text |
| assigned_to_actor_id | uuid | NULL | — | actor FK; CK set ⇔ `ASSIGNED` | — |
| matching_run_id | uuid | NULL | — | FK→ `matching_runs`; CK set for `OPENED`/`RESOLVED` | — |
| occurred_at | timestamptz | NN | `now()` | — | — |

Indexes: `(ws, exception_id, occurred_at)`. Trigger: reject `UPDATE`.

---

## Module I — Approvals *(implemented: V11)*

Implementation notes (V11): requests cascade with their invoice and evidence run, decisions with their request. This
only serves whole-workspace cleanup: the application never deletes an invoice that has approval history (WF-31).

### `approval_requests`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK**; UK `(ws, id)`; UK `(ws, id, submitted_by_actor_id)` | Submission (second UK backs the decision FK) |
| *ws-owned* | | | | | |
| invoice_id | uuid | NN | — | FK→ `(ws, invoice_id)` → `invoices` | — |
| invoice_revision | integer | NN | — | CK `≥ 1`; UK `(invoice_id, invoice_revision)` | One request per revision |
| matching_run_id | uuid | NN | — | FK→ `matching_runs` | Evidence at submission |
| submitted_by_actor_id | uuid | NN | — | actor FK | Maker |
| assigned_approver_actor_id | uuid | NULL | — | actor FK; CK `≠ submitted_by_actor_id` | Optional routing (D-I1) |
| submitted_at | timestamptz | NN | — | — | — |
| status | varchar(20) | NN | `'PENDING'` | CK `IN ('PENDING','APPROVED','REJECTED')` | — |
| decided_at | timestamptz | NULL | — | CK `(status = 'PENDING') = (decided_at IS NULL)` | — |
| *version* | | | | | |

Indexes: partial **UK** `(invoice_id) WHERE status = 'PENDING'`; `(ws, status, submitted_at)` approval queue;
`(ws, assigned_approver_actor_id) WHERE status = 'PENDING'`.

### `approval_decisions` (append-only)
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK** | Decision |
| *ws-owned* | | | | | |
| approval_request_id | uuid | NN | — | **UK**; FK `(ws, approval_request_id, submitted_by_actor_id)` → `approval_requests(ws, id, submitted_by_actor_id)` | At most one decision per request |
| submitted_by_actor_id | uuid | NN | — | (see FK) | **Intentional copy**, proven correct by the composite FK |
| decided_by_actor_id | uuid | NN | — | actor FK; CK `<> submitted_by_actor_id` | Checker ≠ maker |
| decision | varchar(20) | NN | — | CK `IN ('APPROVED','REJECTED')` | — |
| reason | varchar(500) | NULL | — | CK `decision = 'APPROVED' OR char_length(btrim(reason)) >= 10` | Rejection reason / approval comment |
| decided_at | timestamptz | NN | — | — | — |

Trigger: reject `UPDATE`.

---

## Module J — Audit

### `audit_logs` — *implemented (V3)*
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK** | Event |
| *ws-owned* | | | | | |
| actor_id | uuid | NULL | — | FK→ `(ws, actor_id)` → `demo_actors` | NULL = SYSTEM |
| actor_display_name | varchar(80) | NN | — | — | Snapshot |
| actor_roles | varchar(60) | NN | — | — | Snapshot (`AP_CLERK,APPROVER` / `SYSTEM`) |
| action | varchar(60) | NN | — | CK `~ '^[A-Z][A-Z_]{2,59}$'` | e.g. `INVOICE_SUBMITTED` |
| entity_type | varchar(40) | NN | — | CK UPPER_SNAKE | e.g. `INVOICE` |
| entity_id | uuid | NULL | — | no FK (entity may be deleted, e.g. discarded draft) | — |
| entity_label | varchar(80) | NULL | — | — | Readable reference (`AP-000003`) |
| summary | varchar(300) | NN | — | — | Sentence for the timeline |
| changes | jsonb | NULL | — | CK `jsonb_typeof(changes) = 'object'` | Allow-listed `{field: {from, to}}` |
| request_id | uuid | NULL | — | — | Correlates with logs |
| seq | bigint | NN | identity | **UK** | Total order within one clock tick (V13) |
| occurred_at | timestamptz | NN | `now()` | — | — |

Indexes: `(ws, occurred_at DESC)`; `(ws, entity_type, entity_id, occurred_at DESC)`; `(ws, actor_id)`.
Trigger `trg_audit_logs_append_only` rejects `UPDATE`. Only **committed** business actions are recorded (the row
is written in the same transaction); denied or failed attempts go to structured application logs (D-J1).

---

## Module K — AI invoice extraction *(implemented: V12)*

Implementation notes (V12): **upload first** (approved 2026-11-25). A document is read before any invoice exists, so runs
refer to `ai_extraction_documents` instead of `invoice_documents`; confirming copies the file to the new draft.
`ai_usage_records.outcome` also allows `STARTED`, which holds the reserved worst-case cost while a call runs.

### `ai_extraction_documents`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK**; UK `(ws, id)` | Uploaded file without an invoice |
| *ws-owned* | | | | | |
| storage_key | varchar(200) | NN | — | **UK** | Random key |
| original_filename / media_type / size_bytes / sha256 | — | NN | — | same CKs as `invoice_documents` | Sanitised metadata |
| uploaded_at / uploaded_by_actor_id | timestamptz / uuid | NN | — | actor FK | — |
| content_removed_at | timestamptz | NULL | — | — | Bytes deleted (failed, discarded, or confirmed) |

### `ai_extraction_runs`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK**; UK `(ws, id)` | One extraction attempt |
| *ws-owned* | | | | | |
| extraction_document_id | uuid | NN | — | FK→ `(ws, …)` → `ai_extraction_documents` CASCADE | Source document |
| invoice_id | uuid | NULL | — | FK→ `(ws, invoice_id)` → `invoices` SET NULL (invoice_id); partial **UK** | Draft created on confirmation |
| provider / model | varchar(40) / varchar(80) | NN | — | — | e.g. provider name, model id |
| schema_version | integer | NN | — | CK `> 0` | Output schema validated against |
| status | varchar(20) | NN | `'PENDING'` | CK `IN ('PENDING','SUCCEEDED','FAILED','TIMED_OUT')` | Technical outcome |
| review_status | varchar(20) | NN | `'NOT_REVIEWED'` | CK `IN ('NOT_REVIEWED','CONFIRMED','DISCARDED')`; confirmed ⇒ status `SUCCEEDED` | Human decision |
| structured_output | jsonb | NULL | — | CK object | Schema-validated output, kept for traceability |
| error_code | varchar(40) | NULL | — | — | Stable code (`TIMEOUT`, `SCHEMA_INVALID`…) |
| safe_error_message | varchar(300) | NULL | — | — | Never contains secrets, prompts or document text |
| requested_by_actor_id / reviewed_by_actor_id | uuid | NN / NULL | — | actor FKs | — |
| created_at / completed_at / reviewed_at | timestamptz | NN / NULL / NULL | — | — | — |

Indexes: `(ws, created_at DESC)` plus FK indexes.

### `ai_extracted_fields`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK** | One extracted field |
| *ws-owned* | | | | | |
| extraction_run_id | uuid | NN | — | FK→ `(ws, …)` → `ai_extraction_runs` | — |
| field_path | varchar(100) | NN | — | CK `~ '^[a-zA-Z]+(\[[0-9]{1,2}\]\.[a-zA-Z]+)?$'`; UK `(extraction_run_id, field_path)` | e.g. `invoiceNumber`, `lines[0].quantity` |
| extracted_value | varchar(500) | NULL | — | — | Model value (as text; NULL = not found) |
| confidence | numeric(4,3) | NULL | — | CK `BETWEEN 0 AND 1` | Where the provider supplies it |
| review_state | varchar(20) | NN | `'UNREVIEWED'` | CK `IN ('UNREVIEWED','ACCEPTED','CORRECTED','REJECTED')` | Per-field review |
| corrected_value | varchar(500) | NULL | — | CK set ⇔ `CORRECTED` | Human correction |

### `ai_usage_records` (survives workspace deletion)
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK** | One provider call |
| workspace_id | uuid | NULL | — | FK→ `demo_workspaces` **ON DELETE SET NULL** | Quota per workspace; history kept |
| operation | varchar(20) | NN | — | CK `IN ('EXTRACTION','EXPLANATION','ASSISTANT')` | — |
| provider / model | varchar(40) / varchar(80) | NN | — | — | — |
| input_tokens / output_tokens | integer | NN | `0` | CK `≥ 0` | — |
| estimated_cost_usd | numeric(12,6) | NN | `0` | CK `≥ 0` | Budget control |
| outcome | varchar(20) | NN | — | CK `IN ('STARTED','SUCCEEDED','FAILED','TIMED_OUT','REJECTED_QUOTA')` | — |
| latency_ms | integer | NULL | — | CK `≥ 0` | — |
| created_at | timestamptz | NN | `now()` | — | 90-day retention |

Indexes: `(created_at)` global daily budget; `(workspace_id, created_at)` workspace quota.

---

## Module L — AI finance assistant *(optional — recommended **not** to build for the MVP, D-L1)*

### `ai_conversations`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK**; UK `(ws, id)` | Conversation |
| *ws-owned* | | | | | Deleted with the workspace |
| actor_id | uuid | NN | — | actor FK | Who asked |
| created_at / last_message_at | timestamptz | NN | — | — | — |

### `ai_messages`
| Column | Type | Null | Default | Constraints | Purpose |
|---|---|---|---|---|---|
| id | uuid | NN | — | **PK** | Message |
| *ws-owned* | | | | | |
| conversation_id | uuid | NN | — | FK→ `(ws, conversation_id)` → `ai_conversations` | — |
| role | varchar(20) | NN | — | CK `IN ('USER','ASSISTANT')` | — |
| content | varchar(4000) | NN | — | — | Question or answer (no document text, no secrets) |
| source_refs | jsonb | NULL | — | CK array | `[{entityType, entityId, label}]` cited records |
| created_at | timestamptz | NN | `now()` | — | — |

Indexes: `(ws, conversation_id, created_at)`.
