# FinPilot AI — Implementation Progress

**Last verified:** 2026-11-16, against the repository at commit `c9e867c` (plus the documentation commit that adds
this file). Status here is derived from the code, Git history and **test runs actually executed**; when this file
and the repository disagree, the repository wins.

Phase definitions: [development-roadmap.md](development-roadmap.md) (authoritative, Phase 1–11).

## Current position

| | |
|---|---|
| **Current phase** | Phase 2 design refreshed for the master roadmap — **awaiting re-approval**. Phase 3 is partly implemented (approved earlier). |
| **Next recommended task** | Phase 3, task 3.5 — synthetic seed framework (`WorkspaceSeeder`, deterministic `seed_version` 1), only after design approval. |
| **Blocked on** | Your review of the refreshed Phase 2 design (see "Decisions awaiting approval"). |

## Phase status

| Phase | Status | Evidence |
|---|---|---|
| 1 — Project foundation | ✅ Complete | Commits `481679f`, `332531e`, `074e058`, `065c611`; tests below |
| 2 — System & business design | 🟡 Approved earlier (`101f209`); refreshed for the master roadmap in this update — awaiting re-approval | `docs/business-workflows.md`, `database-design.md`, `api-design.md`, `security-design.md`, `ui-design.md` |
| 3 — Demo auth, isolation & security | 🟡 In progress | See task table |
| 4–11 | ⏳ Not started | — |

### Phase 3 tasks

| Task | Status | Implementation | Commit |
|---|---|---|---|
| 3.1 Session/actor migrations | ✅ | `V2__demo_actors_and_sessions.sql`, `V3__audit_logs_sequences_idempotency.sql` | `9ee2ccb`, `57411f6` |
| 3.2 Demo session creation | ✅ | Opaque 256-bit token, SHA-256 hash only, HttpOnly SameSite=Strict cookie, idle 60 min / absolute 4 h, revocation, HMAC CSRF, demo-creation rate limit and global cap | `9ee2ccb` |
| 3.3 Workspace isolation | ✅ | Server-derived `DemoPrincipal`; workspace-scoped repositories (architecture test); strict JSON rejects `workspaceId`; 404 for foreign ids; composite workspace FKs | `9ee2ccb`, `57411f6`, `c9e867c` |
| 3.4 Demo actors and roles | ✅ | AP Clerk, Approver, Finance Manager (both roles); audited identity switching with token rotation; `@PreAuthorize` role checks | `9ee2ccb`, `57411f6` |
| 3.5 Demo seed data | ⏳ Pending | Identities are seeded today; finance seed framework not built | — |
| 3.6 Workspace reset (+ expiry cleanup) | ⏳ Pending | Design done (security-design §8–9); "End demo" already expires a workspace | — |
| 3.7 Security tests | 🟡 Mostly done | Expired/invalid sessions, CSRF, Fetch Metadata, roles, cross-workspace (table-driven catalogue + schema rules), rate limits. **Missing:** reset isolation (I-8) — comes with 3.6 | `9ee2ccb`, `57411f6`, `c9e867c` |

Also delivered in Phase 3 (from the security design): append-only audit trail written in the business transaction,
per-workspace document numbering, idempotency keys, RFC 9457 errors with `code` + `requestId`, request-id
correlation in logs and audit, per-session mutation rate limit.

## Verified tests (run 2026-11-16 on Windows, local PostgreSQL 18.7)

| Suite | Command | Result |
|---|---|---|
| Backend unit + web slice | `mvnw.cmd verify` (Surefire) | **48 passed**, 0 failed |
| Backend PostgreSQL integration | `mvnw.cmd verify` (Failsafe, `finpilot_test`) | **59 passed**, 0 failed |
| Frontend unit/component | `npm test` | **20 passed** (4 files) |
| Frontend static checks | `npm run typecheck`, `lint`, `format:check`, `build` | all OK |
| Dependency audit (frontend runtime) | `npm audit --omit=dev` | 0 vulnerabilities |
| Dev database | `flyway_schema_history` in `finpilot_dev` | V1, V2, V3 applied, success |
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
| Three seeded identities incl. Finance Manager | Makes the identity-based maker-checker rule demonstrable | business-workflows §1 |

## Decisions awaiting approval (Phase 2 refresh)

New or changed in this update — details in the linked documents:

1. **BD-17** document preview inline with `CSP: sandbox` (business-workflows §6, security-design §10).
2. **BD-18** each matching result stores the tolerance it applied (database-design §3.15).
3. **BD-19** AI provider chosen in Phase 9 behind an interface; AI security boundaries (security-design §13).
4. Reason code renamed `MISSING_RECEIPT` → `MISSING_GOODS_RECEIPT`, table `ai_extractions` → `ai_extraction_results` (master roadmap names).
5. OpenAPI generated with springdoc-openapi from Phase 4 (new dependency; api-design §6).
6. Explicit prohibited-operations table and matching-status lifecycle (business-workflows §3.7–3.9).
7. Data-retention table (database-design §7) and reset handling of sessions, documents and generated data (security-design §9).
8. UI specs for the matching comparison, AI extraction review and finance assistant (ui-design §9–10).
9. Update `CLAUDE.md` "Current milestone" (known defect 1).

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

## Next recommended step

After design approval: **Phase 3, task 3.5 — synthetic seed framework.** It comes next because reset (3.6) must
re-create a seeded workspace, and every later module (suppliers first) plugs its demo data into the same framework.
