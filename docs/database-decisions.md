# FinPilot AI — Database Design Decisions

The decision log for the relational design. Each entry gives the choice, the alternatives considered and the reason.
The design was approved on 2026-11-16, including D-D2 and D-L1. "Proposed" entries are part of the approved design and become "Implemented" when their migration lands.

## 1. Changes from the earlier design

| Earlier (architecture.md / first database-design) | Now | Why |
|---|---|---|
| `matching_results` (one row per invoice) | `matching_rule_versions` + `matching_runs` + `matching_line_results` + `matching_discrepancies` | Every run is kept and reproducible; rule changes do not rewrite history |
| `ap_exception_notes` | `ap_exception_events` (OPENED, NOTE_ADDED, ASSIGNED, RESOLVED) | One append-only timeline instead of notes plus status columns |
| `ai_extractions` (single row with JSON) | `ai_extraction_runs` + `ai_extracted_fields` | Per-field confidence and an accepted/edited flag that can be queried |
| Seed version as a bare integer | New global `demo_seed_versions` + FK | Workspaces record which seed produced them; unknown versions are impossible |
| Results reference invoice lines by FK only | Snapshot `invoice_line_number` + FK `ON DELETE SET NULL` | History survives removal of a draft line |

`api-design.md` and `business-workflows.md` still use some earlier names. They are aligned after this design is
approved, in the same commits as the first affected migration.

## 2. Decisions

| ID | Decision | Alternatives | Reason | Status |
|---|---|---|---|---|
| D-A1 | Every business table carries `workspace_id`, with a `(workspace_id, id)` key and composite FKs | Workspace only on root tables; schema per workspace | The database rejects cross-workspace links; one scoped filter per query; thousands of demo workspaces would make schemas impractical | Implemented (V1–V4) |
| D-A2 | UUID primary keys generated in Java | `bigserial` | No enumeration of other visitors' rows; IDs are known before insert | Implemented |
| D-B1 | Permissions live in code (`@PreAuthorize`), with no role/permission tables | RBAC tables | Two fixed roles; tables would add joins without adding behaviour. Upgrade path: a `permissions` table keyed by role, read at startup | Proposed |
| D-D2 | Add a `CLOSED` PO status (short close, with reason) | Only `CANCELLED` | A partly received PO that will not be completed is a common AP case; without it, open quantities stay "billable" forever | **Approved** (2026-11-16) |
| D-D3 | No tax on POs; tax is only on invoices | Tax on PO lines | Matching compares net lines; invoice tax is checked against the stated total. This keeps the money rules simpler | Proposed |
| D-F1 | `invoices.purchase_order_id` is nullable while the invoice is a draft | Required on create | AI-imported drafts may lack a recognisable PO; matching reports `PO_NOT_FOUND` and blocks submission | Proposed |
| D-F2 | That an invoice line's PO line belongs to *the invoice's* PO is checked by matching, not by an FK | Same-parent FK | Drafts may change PO; an FK would force a fixed order of edits. Matching runs before every submission | Proposed |
| D-F3 | Duplicate rule: unique only among **accepted** invoices (partial index); drafts are flagged by matching | Unique on all invoices | Visitors correct drafts; rejected invoices may be resubmitted | Proposed |
| D-G1 | Matching rules are versioned rows; each run snapshots its tolerance | Constants in code only | Explains old results after a rule change | Proposed |
| D-G2 | `invoices.match_status` caches the latest run's result | Always derive from runs | List filters and approval checks need it without a join. The run table stays the source of truth | Proposed |
| D-H1 | Exceptions are cleared only by a re-match (`resolved_by_run_id`); no manual waivers | Waive with reason | Business rule BD-6: no override of deterministic checks in the MVP | Proposed (per BD-6) |
| D-I1 | Optional `assigned_approver_actor_id` (≠ submitter) | Any approver | Makes the maker-checker story visible; NULL means "any APPROVER other than the submitter" | Proposed |
| D-I2 | One request per invoice revision; decisions append-only | Status on invoice only | Re-approval after correction gives a full history | Proposed |
| D-J1 | Audit records committed actions only (written in the business transaction) | Separate transaction that also logs failures | A rolled-back action did not happen; failed attempts belong in application logs | Implemented |
| D-J2 | Append-only by triggers; no separate DB role in the MVP | Restricted role + `SECURITY DEFINER` cleanup; hash chain | Proportionate for synthetic data. The upgrade path is documented in database-constraints §6 | Proposed |
| D-K1 | `ai_usage_records.workspace_id` uses `ON DELETE SET NULL` | CASCADE | Global cost quotas must survive workspace cleanup | Implemented (V12) |
| D-L1 | **Do not** persist assistant conversations in the MVP (V13 optional) | Persist conversations/messages | Avoids storing free text and its retention questions; the assistant can answer from current data | **Approved** (2026-11-16) |
| D-S1 | No PostgreSQL RLS in the MVP; isolation in the application + composite FKs + tests | RLS on all workspace tables | See §3 | Proposed |
| D-C1 | `READ COMMITTED` + row locks in a fixed order + unique constraints | `SERIALIZABLE` with retries | Fewer, predictable conflicts; each race has a named guard and a test | Proposed |

## 3. PostgreSQL Row-Level Security evaluation

**What RLS would give.** A policy `USING (workspace_id = current_setting('app.workspace_id')::uuid)` on every
workspace table. A forgotten `WHERE` clause would return nothing instead of another visitor's rows.

**Costs in this stack.**
- **Connection pooling:** HikariCP reuses connections, so the setting must be applied per transaction
  (`SET LOCAL`), from a Spring hook that runs before the first query. A missed hook means every query fails, or
  with a careless default policy, leaks.
- **Table owner bypass:** the app role owns the tables, and owners bypass RLS unless `FORCE ROW LEVEL SECURITY` is
  set. A clean setup needs a separate migration (owner) role and runtime role. That is a change to database roles
  and credentials, which the current constraints rule out.
- **Background jobs:** cleanup and seeding operate across workspaces or before a session exists, so they need a
  bypass role or policy exceptions.
- **Testing:** every IT would need to set the context. Errors become "0 rows" instead of exceptions, which are harder
  to diagnose.

**Existing protection.**
1. The workspace comes only from the server-side session (`DemoPrincipal`).
2. Workspace-scoped repository methods, enforced by an architecture test.
3. Composite FKs: data from two workspaces cannot be linked even by buggy code.
4. `WorkspaceIsolationIT` probes every endpoint with another workspace's IDs. `SchemaIsolationIT` checks the
   schema from the catalog.

**Recommendation.** No RLS for the MVP (D-S1). It is the right *production* upgrade once separate migration and runtime
roles exist. The schema is already RLS-ready: every workspace table has `workspace_id`, so policies could be added
in one migration without restructuring.

## 4. Trade-offs accepted

- **Redundant `workspace_id` on child tables.** Costs 16 bytes per row and wider indexes. It buys DB-enforced isolation
  and single-column filtering.
- **Aggregate quantity rules in services, not triggers.** They are tested under concurrency. Triggers summing other rows
  would be slower and harder to explain.
- **Statuses as `varchar` + CHECK, not PostgreSQL enums.** Adding a value is a simple constraint swap. Enum
  types cannot remove values.
- **No soft delete.** Business records are cancelled, closed or rejected, never deleted. Workspace cleanup is a hard
  delete by design.

## 5. Questions resolved at approval (2026-11-16)

1. **D-D2:** add the `CLOSED` PO status (affects the uncommitted V5 draft)?
2. **D-L1:** confirm that assistant conversations are not persisted (drops optional V13)?
3. **Migration order:** confirm V6 (`demo_seed_versions`) lands in Phase 5, directly after V5.
4. **Terminology:** approve aligning `api-design.md` and `business-workflows.md` with the new table names when
   each module is implemented.
