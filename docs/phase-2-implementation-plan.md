# FinPilot AI — Demo Security & First Feature: Slice Plan

**Status:** Approved; slices 1–3 implemented. **Numbering:** this plan was written as "Phase 2, slices 1–6" before
the Phase 1–11 master roadmap. In the authoritative [development-roadmap.md](development-roadmap.md) these slices
are: slices 1–3 → Phase 3 (tasks 3.1–3.4, 3.7) ✅ · slice 4 → task 3.5 (seed) · slice 5 → task 3.6 (reset and
cleanup) · slice 6 → Phase 4 (suppliers). Progress: [implementation-progress.md](implementation-progress.md).
**Inputs:** [business-workflows.md](business-workflows.md) · [database-design.md](database-design.md) ·
[security-design.md](security-design.md) · [api-design.md](api-design.md) · [ui-design.md](ui-design.md)

## Ground rules (carried over from Phase 1)

- One slice at a time: plan → implement → test → summarise → commit. Every slice leaves the app running.
- Local PostgreSQL, no Docker. Integration tests use `finpilot_test` (wiped and re-migrated per run). `finpilot_dev` only receives *new* migrations, applied on app start after each slice is approved.
- V1 is never edited; new migrations are V2+.
- Each slice adds unit, integration and UI tests. Only tests that were actually run are reported.
- The Phase 1 checks stay green: `mvnw verify`, `npm test`, `npm run lint`, `npm run build`.

## Slice overview

```mermaid
flowchart LR
    S1[1 · Demo sessions<br/>and actors] --> S2[2 · Workspace context,<br/>authorization, audit]
    S2 --> S3[3 · Isolation<br/>test harness]
    S3 --> S4[4 · Synthetic seed<br/>framework]
    S4 --> S5[5 · Reset and<br/>expiry cleanup]
    S5 --> S6[6 · Supplier management<br/>end-to-end]
```

**Ordering note:** synthetic data (slice 4) comes before the first business table (slice 6), so slice 4
builds the **seed framework**: a versioned `WorkspaceSeeder` per module, run in order inside the
workspace-creation transaction. At first it seeds only actors. Slice 6 adds the supplier seeder, and later
modules add theirs. This resolves the apparent ordering conflict without seeding data into tables that
don't exist yet.

---

## Slice 1 — Demo sessions and actors

> **Implemented** (commit `9ee2ccb`).

**Scope**
- Migration `V2__demo_actors_and_sessions.sql`: `demo_actors`, `demo_actor_roles`, `demo_sessions`.
- Backend module `demo`:
  - `SessionTokenService` (SecureRandom, SHA-256)
  - `DemoSessionService` (start, current, end, switch actor)
  - `DemoSessionAuthenticationFilter`
  - `CsrfTokenService` (HMAC)
  - cookie writer (dev and prod attributes)
  - rate limit and global cap for session creation
- Endpoints: `POST/GET/DELETE /demo/session(s)`, `PUT /demo/session/actor`.
- `SecurityConfig` evolves from "deny all" to: public = health, ping, `POST /demo/sessions`; everything else under `/api/v1` authenticated; CSRF filter active.
- `.env.example`: `CSRF_SECRET=replace_me_with_32_random_bytes` (placeholder only).
- Frontend:
  - landing page at `/` and System status moved to `/system-status`
  - `SessionProvider`, `RequireSession`
  - `apiClient` POST/PUT/DELETE with `X-CSRF-Token`
  - ActorSwitcher and identity badge
  - `/app` shows an honest "Finance modules arrive in the next slices" placeholder, **not** a mock dashboard

**Acceptance criteria**
1. "Try the demo" creates a workspace with 3 actors and a session in one transaction. The response sets an HttpOnly, SameSite=Strict cookie, and the body contains the identity and CSRF token.
2. The database stores only a 32-byte token hash, never the token.
3. Reloading the page restores the session via `GET /demo/session`.
4. Switching identity rotates the cookie and CSRF token. The old cookie gets `401` and the old CSRF token `403`.
5. Expired, revoked or garbage cookies get `401`; mutating requests without a valid CSRF token get `403`.
6. The 11th session creation per hour from one IP gets `429`. Exceeding the global cap gets `503`.
7. The Phase 1 status page and all Phase 1 tests still pass.

**Tests:**
- unit: token generation and length, hashing, HMAC CSRF (including a constant-time compare path)
- WebMvc: cookie attributes, 401 and 403 paths
- integration: start, current, switch, end against PostgreSQL, plus S-1…S-8 from security-design §12.2
- Vitest: landing, SessionProvider bootstrap, ActorSwitcher, CSRF header attached

## Slice 2 — Workspace context, authorization and audit foundation

> **Implemented.** Deviation: the repository/API rules are enforced by a plain JUnit test using Spring's
> classpath scanner instead of ArchUnit, so no new dependency was needed. The Fetch Metadata check also rejects
> `same-site` (not only `cross-site`), because the SPA and API share one origin.

**Scope**
- `CurrentActor` / `DemoPrincipal` access; method security (`@EnableMethodSecurity`, `@PreAuthorize`).
- Workspace-scoped repository convention (`Repository<…>` base with `…ByWorkspaceIdAndId` only), plus an **ArchUnit** rule (approval needed).
- Migration `V3__audit_logs_sequences_idempotency.sql`: `audit_logs` with append-only trigger, `workspace_sequences`, `idempotency_keys`.
- `AuditService` (same-transaction writes, allow-listed `changes`). Session events from slice 1 start being audited.
- Error model: a stable `code` and `requestId` in problem details; the 409/422/429 mappings; Jackson `FAIL_ON_UNKNOWN_PROPERTIES`.
- Fetch Metadata filter; mutation rate limit per session; MDC `requestId`.

**Acceptance criteria**
1. A request's workspace comes only from the session. No controller or DTO accepts `workspaceId`, and sending one gets `400`.
2. Role-protected test endpoints return `403` for the wrong role, and the Finance Manager passes both role checks.
3. An `UPDATE` on `audit_logs` fails in PostgreSQL; audit rows are rolled back with a failed business transaction.
4. The ArchUnit rule fails the build when a workspace-owned repository exposes `findById` or `findAll`.
5. Sequence numbers are gap-tolerant but never duplicated under 20 concurrent requests.

**Tests:** ArchUnit; integration tests for audit immutability and rollback, sequence concurrency and
idempotency replay/reuse; WebMvc tests for the error `code` mapping; Fetch Metadata `403`.

## Slice 3 — Workspace isolation test harness

> **Implemented.** `IsolationEndpointCatalog` + `WorkspaceIsolationIT` (one dynamic test per attack; A's data is
> compared with a digest of every table that has a `workspace_id` column, discovered from PostgreSQL) and
> `SchemaIsolationIT` (FK/index rules read from `pg_constraint`/`pg_index`, plus direct-SQL proofs).
> **Mutation check:** planting an unscoped actor lookup made the architecture test fail at build time and, with
> that test skipped, 3 runtime isolation attacks fail. It also exposed a real bug (a constraint violation flushed by
> `AuditService` surfaced as HTTP 500) — fixed to return 409, with a regression test.
> Reset isolation (I-8) is added with slice 5.

**Scope**
- `TwoWorkspaceFixture` (sessions A and B, each with its own workspace).
- `IsolationEndpointCatalog` plus a **completeness test**: every `/api/v1` controller mapping must be registered, or explicitly marked public/session-level. New endpoints therefore can't skip isolation tests.
- Table-driven tests I-1…I-9 (security-design §12.1) for the endpoints that exist: session and actor endpoints now, suppliers in slice 6, and every later module adds rows.
- DB-level proof: a direct SQL cross-workspace insert into `demo_sessions` / `demo_actor_roles` fails on the composite FK.

**Acceptance criteria**
1. B can't read, switch to or modify anything of A's (`404`), and A's rows are unchanged afterwards (version and status asserted).
2. The completeness test fails when a new controller mapping isn't catalogued. This is demonstrated with a temporary test controller.
3. The suite runs in under 30 s locally.

**Tests:** the harness itself is the deliverable, and it runs in `mvnw verify`.

## Slice 4 — Synthetic demo data (seed framework)

**Scope**
- A `WorkspaceSeeder` interface (`order()`, `seed(workspaceId, SeedContext)`) and a `SeedService` that runs all seeders inside the session-creation transaction and records `seed_version`.
- The seed is **deterministic**: fixed records, dates relative to the workspace creation date, and no randomness except UUIDs.
- The actor seeder (3 identities) moves from slice 1 into this framework.
- A seed content catalogue (`docs/` table) that later slices extend.

**Acceptance criteria**
1. Two new workspaces get identical seed content except for IDs and timestamps.
2. Seeding failure rolls back the whole demo start: no orphan workspace or session.
3. Seed run time stays under 300 ms (measured and logged in a test, not claimed).
4. All seeded e-mails use reserved example domains; a test scans the seed output.

**Tests:** integration tests for determinism, rollback with an injected failing seeder, and the e-mail domain check.

## Slice 5 — Workspace reset and expiry cleanup

**Scope**
- `POST /demo/workspace/reset` (atomic replacement, security-design §9), its rate limit and the `WORKSPACE_RESET` audit event.
- `WorkspaceCleanupJob` (`@Scheduled`, advisory lock, batch delete, grace period) with configurable timings.
- Frontend: Workspace page with expiry countdown, type-to-confirm reset dialog, End demo.

**Acceptance criteria**
1. After a reset, the session works with a fresh workspace and keeps the same identity (`actor_key`). The old workspace is `EXPIRED`, and its IDs return `404`.
2. The new workspace's audit starts with `WORKSPACE_RESET`, which references the previous workspace.
3. A reset of workspace B leaves workspace A untouched (I-8).
4. A failure injected during reset leaves the old workspace active and the session unchanged.
5. The cleanup job deletes only `EXPIRED` workspaces past the grace period. Two concurrent job runs don't double-process.

**Tests:** integration tests for reset atomicity, scope and audit; cleanup selection and the advisory lock
(using an injected `Clock`, with no sleeping in tests); Vitest for the reset dialog (confirmation text
required) and the countdown.

## Slice 6 — Supplier management (first complete business feature)

**Scope**
- Migration `V4__suppliers.sql`.
- Module `supplier` with `api`, `application`, `domain` and `persistence` layers. Endpoints are in api-design §3.3.
- Audit events for every supplier action; a supplier seeder (4 suppliers, 1 inactive); isolation catalog entries.
- Frontend: Suppliers list (search, status filter, pagination), detail, create and edit forms, deactivate/reactivate confirmation. All loading, empty, error and success states from ui-design §6. **TanStack Query + React Hook Form + Zod** (approval needed).
- First **Playwright** E2E (approval needed): start demo → create supplier → see it in the audit → switch to approver → the create button is disabled and a direct API call returns `403`.

**Acceptance criteria (BR-03)**
1. The clerk can list, create, edit, deactivate and reactivate suppliers. The approver can only read.
2. A duplicate `supplierCode` in the same workspace gets `409 DUPLICATE_SUPPLIER_CODE`; the same code in another workspace is allowed.
3. Concurrent edits with a stale `version` get `409 VERSION_CONFLICT`, and the UI offers a reload.
4. Contact e-mail outside the reserved domains gets `400` with a field error.
5. Each change writes exactly one audit event, with the actor and an allow-listed before/after diff.
6. Isolation tests I-1…I-4 pass for every supplier endpoint.
7. New workspaces include the seeded suppliers.

**Tests:**
- domain unit tests: code format, status transitions
- WebMvc: validation and role `403`
- integration: CRUD, uniqueness per workspace, optimistic locking, audit, isolation
- Vitest: list states, form validation, error mapping
- Playwright: E2E above

---

## Decisions requiring your approval before slice 1

| # | Decision | Recommendation |
|---|---|---|
| P2-1 | Business assumptions BD-1…BD-16 | Approve as proposed in [business-workflows.md §6](business-workflows.md#6-open-business-decisions-need-your-confirmation) |
| P2-2 | Session model: opaque token, SHA-256 hash, custom table, no JWT or Spring Session | Approve |
| P2-3 | CSRF: HMAC session-bound token in `X-CSRF-Token` + SameSite=Strict + Fetch Metadata; new `CSRF_SECRET` env var | Approve |
| P2-4 | Production hosting must serve `/api` from the same site as the UI (reverse proxy) | Approve; verify the host in Phase 8 |
| P2-5 | Reset = atomic replacement with a new workspace; audit discarded with the old workspace | Approve |
| P2-6 | Third identity "Finance Manager" with both roles | Approve; it makes maker-checker demonstrable |
| P2-7 | New dependencies: ~~**ArchUnit** (test)~~ not needed (see slice 2), **TanStack Query**, **React Hook Form + Zod** (frontend), **Playwright** (E2E, downloads browsers), **springdoc-openapi** (API docs) | Approve individually; each is installed only in the slice that needs it |
| P2-8 | In-memory rate limiting (single instance), no Redis | Approve |
| P2-9 | Rename business "Exception" to `ap_exceptions` / `ExceptionCase` | Approve |
| P2-10 | Update `development-roadmap.md` so Phase 2 includes demo sessions, seed and reset (originally Phase 3) | Approve; done as a docs commit at the start of slice 1 |

## Risks and mitigations

| Risk | Mitigation |
|---|---|
| Custom session/CSRF code has subtle bugs | Small, focused classes; Spring's `CsrfFilter` and `SecurityContext` reused; exhaustive negative tests (§12) |
| Cascade delete of a large workspace is slow | Workspaces are tiny (~60 rows); batch size 50; FK indexes on every child |
| Hosting can't proxy `/api` same-site | Known before Phase 8; fallback design documented (SameSite=None + CORS allow-list + CSRF) with its tradeoffs |
| Scope creep in slice 6 UI | UI limited to supplier screens + shell; dashboard waits for the invoice modules |
