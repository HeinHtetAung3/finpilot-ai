# FinPilot AI — Flyway Migration Plan

How the approved design reaches the database. Nothing in this document has been executed. Each migration is written,
tested against `finpilot_test` and committed in its own roadmap slice, and only after the design is approved.

## 1. Rules

1. **Applied migrations are immutable.** V1–V4 are applied to `finpilot_dev` and are never edited. Changes to their
   tables arrive as new versions (`ALTER TABLE …`).
2. **One migration per module slice**, named `V<n>__<module>.sql`. It lands in the same commit as the entities, services
   and tests that use it.
3. **Additive and forward-only.** There are no down migrations. A mistake in an applied version is fixed by a new version.
   `flyway clean` is disabled outside the test profile.
4. **Hibernate validates, never generates** (`ddl-auto: validate`). The application refuses to start if entities and
   schema disagree.
5. **Tests migrate an empty `finpilot_test` from V1** on every run, behind the database-name guard (`*_test` only).
   `finpilot_dev` is migrated only when the application starts normally, after the slice is approved and committed.
6. **Back-fill before constraining.** A new NOT NULL column or FK on an existing table is added nullable or
   `NOT VALID`, back-filled, then validated or set NOT NULL, all in one migration.
7. **Constraint names are stable API** (`ck_`, `fk_`, `uk_`, `ix_`, `trg_`). Exception mapping and tests refer to them.

## 2. Roadmap

| Version | Content | Phase | State |
|---|---|---|---|
| V1 | `demo_workspaces` | 2 | Applied |
| V2 | `demo_actors`, `demo_actor_roles`, `demo_sessions` | 2 | Applied |
| V3 | `audit_logs` (+ append-only trigger), `workspace_sequences`, `idempotency_keys` | 2–3 | Applied |
| V4 | `suppliers` | 4 | Applied |
| V5 | `purchase_orders`, `purchase_order_items` | 5 | Applied (`fce1c99`) |
| V6 | `demo_seed_versions` + FK from `demo_workspaces.seed_version` | 5 | Applied (Phase 5 slice 2) |
| V7 | `goods_receipts` (with `UNIQUE (workspace_id, id, purchase_order_id)`), `goods_receipt_items`; generic `reject_update()` trigger function; seed version 4 row | 5 | Applied (Phase 5 slice 4) |
| V8 | `invoices`, `invoice_items`, `invoice_documents`; seed version 5 row | 6 | Applied (Phase 6 slice 1) |
| V9 | `matching_rule_versions` (seeded v1), `matching_runs`, `matching_line_results`, `matching_discrepancies` | 7 | Applied (Phase 7 slice 1) |
| V10 | `ap_exceptions`, `ap_exception_events`; seed version 6 row | 7 | Applied (Phase 7 slice 2) |
| V11 | `approval_requests`, `approval_decisions`; seed version 7 row | 8 | Applied (Phase 8 slice 1) |
| V12 | `ai_extraction_documents`, `ai_extraction_runs`, `ai_extracted_fields`, `ai_usage_records` | 9 | Applied (Phase 9 slice 1) |
| V13 | `audit_logs.seq` (total order of audit events) | 9 | Committed (Phase 9 slice 3); applied to `finpilot_test` only |
| later | `ai_conversations`, `ai_messages` | 10+ | **Optional**: only if D-L1 is reversed |

Version numbers are assigned when a migration is committed. If a slice needs an extra migration (for example an
index found during load testing), later numbers shift. The order of dependencies does not change.

## 3. Notes per migration

**V5 — purchase orders (existing draft).** Before commit, compare the draft with
[database-data-dictionary.md](database-data-dictionary.md) Module D:
- statuses include `CLOSED`, plus `closed_at` and `close_reason` with consistency CHECKs (D-D2 approved; done);
- `UNIQUE (workspace_id, id)` exists on both tables (composite-FK target);
- `ck_purchase_order_items_line_amount` uses `round(quantity * unit_price, 2)`;
- there is no tax column (D-D3).

Then run the full test suite, which had not been re-run after the last `PendingChanges` fix.

**V6 — seed versions.** Create the table, insert rows 1–3 (the versions that may already appear in
`demo_workspaces.seed_version`), and only then add `fk_demo_workspaces_seed_version`. The FK is added `NOT VALID`
and then validated, so existing rows are checked without a long lock. `WorkspaceSeedService.SEED_VERSION` and the
newest row must match; a test asserts this.

**V7 — goods receipts.** Relies on V5's `(workspace_id, purchase_order_id, id)` key on `purchase_order_items` and adds
`(workspace_id, id, purchase_order_id)` on `goods_receipts`. Together they make the same-parent FK possible ("a receipt
line refers to a line of the receipt's own PO"). It also introduces the reusable `reject_update()` trigger
function (receipts are immutable, WF-23) and the catalogue row for seed version 4. The short-close transition
(`CLOSED`, D-D2) ships in the same slice.

**V8 — invoices.** Reuses V7's `reject_update()` trigger function (V3's audit-specific function is left as it is).
The partial unique index on accepted invoice numbers and the `payment_ready_at` CHECK land here.

**V9 — matching.** Seeds `matching_rule_versions` with version 1 (tolerances from business-requirements). Any later
rule change is a new row in a new migration, never an update to an old row.

**V11 — approvals.** Needs `UNIQUE (workspace_id, id, submitted_by_actor_id)` on `approval_requests` for the
maker-checker composite FK.

**V12 — AI.** `ai_usage_records.workspace_id` uses `ON DELETE SET NULL`, so global cost quotas survive workspace
cleanup.

## 4. Verification per migration

Each slice runs, against `finpilot_test` only:
1. `FlywayMigrationIT`: migrates from empty to the latest version and checks the version count.
2. `SchemaIsolationIT`: every new workspace-owned table has `workspace_id NOT NULL`, the `(workspace_id, id)` key,
   composite FKs and the cascade to `demo_workspaces`. New tables are discovered from the catalog automatically.
3. Constraint tests for the new table ([database-testing-strategy.md](database-testing-strategy.md)).
4. Application start-up with `ddl-auto: validate`.

After the commit, the developer starts the application normally, and Flyway applies the new version to `finpilot_dev`.
Nothing drops, truncates or resets `finpilot_dev`.

## 5. Rollback

- **Before it reaches dev:** fix the file. Only `finpilot_test` has seen it, and it is rebuilt on every run.
- **After it reaches dev:** write a corrective migration. Editing the applied file would break Flyway's checksum
  validation, which is intended.
- **Disaster on dev (demo data only):** recreating `finpilot_dev` is a manual, user-approved step. It is never
  automated.
