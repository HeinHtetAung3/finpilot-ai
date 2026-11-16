# FinPilot AI — Implementation Progress

**Last verified:** 2026-11-16, against the repository after Phase 3 task 3.5 (seed framework). Status here is derived from the code, Git history and **test runs actually executed**; when this file
and the repository disagree, the repository wins.

Phase definitions: [development-roadmap.md](development-roadmap.md) (authoritative, Phase 1–11).

## Current position

| | |
|---|---|
| **Current phase** | Phase 3 — demo authentication, workspace isolation & security (tasks 3.1–3.5 done). |
| **Next recommended task** | Phase 3, task 3.6 — workspace reset and expiry cleanup, incl. the reset-isolation test (I-8). |
| **Blocked on** | Nothing; awaiting your go-ahead for 3.6. |

## Phase status

| Phase | Status | Evidence |
|---|---|---|
| 1 — Project foundation | ✅ Complete | Commits `481679f`, `332531e`, `074e058`, `065c611`; tests below |
| 2 — System & business design | ✅ Approved (`101f209`); refresh for the master roadmap approved (`381111c`) | `docs/business-workflows.md`, `database-design.md`, `api-design.md`, `security-design.md`, `ui-design.md` |
| 3 — Demo auth, isolation & security | 🟡 In progress | See task table |
| 4–11 | ⏳ Not started | — |

### Phase 3 tasks

| Task | Status | Implementation | Commit |
|---|---|---|---|
| 3.1 Session/actor migrations | ✅ | `V2__demo_actors_and_sessions.sql`, `V3__audit_logs_sequences_idempotency.sql` | `9ee2ccb`, `57411f6` |
| 3.2 Demo session creation | ✅ | Opaque 256-bit token, SHA-256 hash only, HttpOnly SameSite=Strict cookie, idle 60 min / absolute 4 h, revocation, HMAC CSRF, demo-creation rate limit and global cap | `9ee2ccb` |
| 3.3 Workspace isolation | ✅ | Server-derived `DemoPrincipal`; workspace-scoped repositories (architecture test); strict JSON rejects `workspaceId`; 404 for foreign ids; composite workspace FKs | `9ee2ccb`, `57411f6`, `c9e867c` |
| 3.4 Demo actors and roles | ✅ | AP Clerk, Approver, Finance Manager (both roles); audited identity switching with token rotation; `@PreAuthorize` role checks | `9ee2ccb`, `57411f6` |
| 3.5 Demo seed data | ✅ | `WorkspaceSeeder` framework (`demo.seed`): ordered, versioned (`SEED_VERSION` 1 = identities), runs in the demo-start transaction, `WORKSPACE_SEEDED` audit event. Finance records are added by each module's seeder (Phase 4+) | this commit |
| 3.6 Workspace reset (+ expiry cleanup) | ⏳ Pending | Design done (security-design §8–9); "End demo" already expires a workspace | — |
| 3.7 Security tests | 🟡 Mostly done | Expired/invalid sessions, CSRF, Fetch Metadata, roles, cross-workspace (table-driven catalogue + schema rules), rate limits. **Missing:** reset isolation (I-8) — comes with 3.6 | `9ee2ccb`, `57411f6`, `c9e867c` |

Also delivered in Phase 3 (from the security design): append-only audit trail written in the business transaction,
per-workspace document numbering, idempotency keys, RFC 9457 errors with `code` + `requestId`, request-id
correlation in logs and audit, per-session mutation rate limit.

## Verified tests (run 2026-11-16 on Windows, local PostgreSQL 18.7)

| Suite | Command | Result |
|---|---|---|
| Backend unit + web slice | `mvnw.cmd verify` (Surefire) | **55 passed**, 0 failed |
| Backend PostgreSQL integration | `mvnw.cmd verify` (Failsafe, `finpilot_test`) | **64 passed**, 0 failed |
| Seed acceptance (3.5) | `WorkspaceSeedIT`, `WorkspaceSeedFailureIT` | deterministic content across workspaces; failure rolls back everything; median seed **5 ms** (budget 300 ms); no non-example e-mail domains |
| Frontend unit/component | `npm test` | **20 passed** (4 files) |
| Frontend static checks | `npm run typecheck`, `lint`, `format:check`, `build` | all OK |
| Dependency audit (frontend runtime) | `npm audit --omit=dev` | 0 vulnerabilities |
| Dev database | `flyway_schema_history` in `finpilot_dev` | V1, V2, V3 applied, success (3.5 needs no migration) |
| Runtime (3.5) | `POST /api/v1/demo/sessions` against `finpilot_dev` | 201; audit starts with `WORKSPACE_SEEDED` (SYSTEM) then `SESSION_STARTED` |
| Runtime | `GET /actuator/health` via Vite proxy | 200 UP |
| Isolation mutation check | planted unscoped lookup (then reverted) | caught by architecture test and by 3 runtime isolation tests |

*Not run:* Playwright E2E (not installed yet — Phase 10), backend dependency vulnerability scan (Phase 10).

## Known defects and gaps

| # | Item | Severity | Plan |
|---|---|---|---|
| 1 | `CLAUDE.md` "Current milestone" still says *Phase 1 foundation only / do not implement finance modules*, and its stack line lists Docker Compose and Testcontainers | Docs (misleading for future sessions) | Proposed update awaiting your approval (CLAUDE.md is your instruction file) |
| 2 | `architecture.md` still lists Testcontainers and `infrastructure/docker-compose.yml` | Docs | Note the local-PostgreSQL decision there, or leave as historical — your call |
| 3 | Reset isolation test (I-8) missing | Test gap | Task 3.6 |
| 4 | Rate limits are in-memory (per instance) | Accepted limitation | Documented; revisit only if the deployment runs several instances |
| — | Fixed during Phase 3: constraint violations flushed by `AuditService` returned 500 instead of 409 | Fixed | `c9e867c`, regression test in `AuditLogIT` |

## Architectural decisions (implemented)

| Decision | Reason | Where |
|---|---|---|
| Modular monolith, `api / application / domain / persistence` per module | Clear boundaries without distributed complexity | backend packages |
| Local PostgreSQL, no Docker; tests use a dedicated `finpilot_test` database | Developer's environment; real PostgreSQL semantics in tests | README, `CleanTestDatabaseConfig` |
| Opaque session tokens, hash-only storage, no JWT/Spring Session | Instant revocation; DB leak yields no usable cookies | security-design §2 |
| Session-bound HMAC CSRF token + SameSite=Strict + Fetch Metadata | Three independent CSRF layers; no extra storage | security-design §4 |
| Workspace from session only; composite workspace FKs | Isolation enforced by service *and* database | database-design §1, §4 |
| Audit in the same transaction, append-only trigger | Change and audit commit or fail together; history immutable | V3, `AuditService` |
| Architecture rules as plain JUnit (no ArchUnit) | Same guarantee without a new dependency | `WorkspaceIsolationArchitectureTest` |
| Pluggable, versioned seeders in the workspace-creation transaction | Each module owns its demo data; a demo starts complete or not at all | `demo.seed`, business-workflows §5.1 |
| Three seeded identities incl. Finance Manager | Makes the identity-based maker-checker rule demonstrable | business-workflows §1 |

## Decisions approved in the Phase 2 refresh (`381111c`)


1. **BD-17** document preview inline with `CSP: sandbox` (business-workflows §6, security-design §10).
2. **BD-18** each matching result stores the tolerance it applied (database-design §3.15).
3. **BD-19** AI provider chosen in Phase 9 behind an interface; AI security boundaries (security-design §13).
4. Reason code renamed `MISSING_RECEIPT` → `MISSING_GOODS_RECEIPT`, table `ai_extractions` → `ai_extraction_results` (master roadmap names).
5. OpenAPI generated with springdoc-openapi from Phase 4 (new dependency; api-design §6).
6. Explicit prohibited-operations table and matching-status lifecycle (business-workflows §3.7–3.9).
7. Data-retention table (database-design §7) and reset handling of sessions, documents and generated data (security-design §9).
8. UI specs for the matching comparison, AI extraction review and finance assistant (ui-design §9–10).
9. *Still open:* update `CLAUDE.md` "Current milestone" (known defect 1) — needs your explicit go-ahead.

## Git references

| Commit | Content |
|---|---|
| `481679f` | Docs and repository baseline |
| `332531e` | Spring Boot scaffold, health, deny-by-default security |
| `074e058` | Local PostgreSQL, Flyway V1, integration tests |
| `065c611` | React frontend, system status |
| `101f209` | Phase 2 design documents |
| `2eb718f` | Roadmap update (earlier numbering) |
| `9ee2ccb` | Demo sessions and identities (Phase 3: 3.1–3.4) |
| `57411f6` | Workspace authorization and audit foundation (Phase 3) |
| `c9e867c` | Workspace isolation test harness (Phase 3: 3.7) |
| `381111c` | Roadmap reconciled with Phase 1–11; Phase 2 design refresh; this progress file |
| *(next)* | Synthetic seed framework (Phase 3: 3.5) |

## Next recommended step

**Phase 3, task 3.6 — workspace reset and expiry cleanup.** Reset re-creates a workspace through the new seed
framework and swaps the session to it atomically; the cleanup job deletes expired workspaces after the grace period.
It completes Phase 3 together with the reset-isolation test (I-8).
