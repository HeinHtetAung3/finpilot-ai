# FinPilot AI — Database Testing Strategy

How the schema rules in [database-constraints.md](database-constraints.md) are proven. This builds on the test
infrastructure that already exists; it adds no new tools or dependencies.

## 1. Environment and safety

| Item | Rule |
|---|---|
| Database | Local PostgreSQL 18, database `finpilot_test` (same engine and version as dev, no H2) |
| Reset | `CleanTestDatabaseConfig` runs `flyway clean` + `migrate` once per test JVM, **only** if `connection.getCatalog()` ends in `_test`; otherwise the run aborts |
| `finpilot_dev` | Never touched by automated tests: no clean, truncate, reset or test data |
| Runner | Surefire for `*Test` (unit, no DB), Failsafe for `*IT` (`./mvnw verify`) |
| Data | Each test creates its own workspace(s) through `WorkspaceSeedService` or the `TwoWorkspaces` helper; tests never depend on each other's rows |
| Credentials | Read from the local environment as in dev; never in test sources |

## 2. Existing coverage to reuse

| Test | What it already proves | Extended by |
|---|---|---|
| `FlywayMigrationIT` | Migrations apply from empty; expected versions present | Each new version |
| `ApplicationStartupIT` | `ddl-auto: validate` accepts entities against the schema | Automatic |
| `SchemaIsolationIT` | Every table with `workspace_id` has it NOT NULL, the `(workspace_id, id)` key, composite FKs, cascade to `demo_workspaces`. It reads PostgreSQL's catalog, so new tables are checked without editing the test | Automatic; allow-list for global tables (`demo_seed_versions`, `matching_rule_versions`) and the SET NULL exception (`ai_usage_records`) |
| `WorkspaceIsolationIT` + `IsolationEndpointCatalog` | Every endpoint returns 404 for another workspace's IDs and leaks nothing in the body | One catalog entry per new endpoint |
| `AuditLogIT` | Audit is append-only (trigger) and written in the same transaction | Same pattern for decisions and exception events |
| `WorkspaceResetIT`, `WorkspaceCleanupIT` | Atomic reset; cleanup deletes the whole workspace graph | New tables join the cascade check |

## 3. Test catalogue for the new design

Each module slice adds one `<Module>SchemaIT` that writes **directly with SQL** (`JdbcClient`). Constraints are
therefore tested without the services that normally keep data valid. Then the `<Module>IT` covers the same rules through the API.

| Category | Examples | Assertion |
|---|---|---|
| **Primary keys / uniqueness** | Duplicate `po_number` within a workspace; same number in another workspace succeeds | `uk_…` violation named; cross-workspace insert succeeds |
| **Foreign keys** | Item with an unknown PO; receipt line whose PO line belongs to a *different* PO (same-parent FK) | `fk_…` violation |
| **Cross-workspace relationships** | Invoice in workspace A referencing supplier of workspace B, by raw SQL | Composite FK rejects it |
| **Duplicate invoices** | Two accepted invoices with `inv-001` and `INV 001` for one supplier; two drafts with the same number (allowed); rejected and resubmitted (allowed) | Partial unique index behaviour |
| **Invalid status / values** | Unknown status, negative quantity, `line_amount` ≠ round(qty × price, 2), `PAYMENT_READY` without `payment_ready_at`, cancelled without reason | `ck_…` violation |
| **Maker-checker** | Decision by the submitter; decision with a forged `submitted_by_actor_id` | CHECK / composite FK violation |
| **Append-only** | `UPDATE` on `audit_logs`, `approval_decisions`, `ap_exception_events` | Trigger exception |
| **Referential actions** | Delete a workspace: every child gone, `ai_usage_records` kept with NULL workspace; delete a draft invoice line: matching history kept with NULL `invoice_item_id` and its snapshot line number | Row counts |
| **Transaction rollback** | Force a failure after the audit insert (existing `*FailureIT` pattern) | No partial rows, no audit row |
| **Concurrency** | See §4 | — |
| **Migrations** | Migrate empty → latest; V6 back-fill (workspaces with seed versions 1–3 survive the FK) | `FlywayMigrationIT` |

Constraint names are asserted (not just "some exception"). A rename therefore fails the test, and the API's error mapping is
covered at the same time.

## 4. Concurrency tests

Two threads, each in its own transaction, are started together with a `CountDownLatch`. A short `pg_sleep` or an
explicit lock-holding transaction forces the interleaving to happen, so the test does not rely on timing luck.

| Scenario | Expected result |
|---|---|
| Two receipts that together exceed the ordered quantity | One commits; the other gets `422 OVER_RECEIPT` after waiting for the PO lock |
| Two invoices that together exceed the received quantity | First submission passes; second matches with `QUANTITY_EXCEEDS_RECEIVED` |
| Same supplier invoice number submitted twice in parallel | One `PENDING_APPROVAL`, one `409 DUPLICATE_INVOICE` |
| Two approvers decide the same request | Exactly one decision row; other gets `409` |
| Two drafts edited with the same version | One saved; other `409 VERSION_CONFLICT` |
| 50 parallel number allocations | 50 distinct, gap-free numbers (already covered for sequences) |
| Reset while another request of the same session runs | The running request finishes; the next request sees the new workspace |

A timeout on each test (e.g. 10 s) turns a deadlock into a clear failure instead of a hung build.

## 5. What is deliberately not tested at the database level

- Allowed status *transitions* (the DB checks values, not transitions): domain unit tests cover them.
- Aggregate quantity rules: service and concurrency tests cover them (§4).
- Role checks: `AuthorizationIT` covers them.
- Performance and index usage: an `EXPLAIN` smoke check runs only for the two hot queries (session lookup, invoice
  list). Demo data volumes make load tests uninformative.
