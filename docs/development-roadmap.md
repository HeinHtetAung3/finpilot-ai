# FinPilot AI — Development Roadmap (authoritative)

**Status of this document:** the authoritative implementation plan, reconciled with the Phase 1–11 master
roadmap. It keeps every requirement from the earlier roadmap; where phases were renumbered, the mapping is noted.
Current status and evidence live in [implementation-progress.md](implementation-progress.md); this file states
*what* each phase must deliver.

**Working principle:** inspect → plan → implement one small slice → test → document → commit. Never rebuild
verified work. Never modify applied Flyway migrations. Never start the next major phase without approval.

**Design baseline (Phase 2 deliverables):** [business-workflows](business-workflows.md) ·
[database-design](database-design.md) · [api-design](api-design.md) · [security-design](security-design.md) ·
[ui-design](ui-design.md) · slice plan: [phase-2-implementation-plan](phase-2-implementation-plan.md)

| Phase | Name | Status |
|---|---|---|
| 1 | Project foundation | ✅ Complete (verified) |
| 2 | System & business design | ✅ Complete (approved; refreshed for the master roadmap) |
| 3 | Demo authentication, workspace isolation & security | ✅ Complete (signed off) |
| 4 | Supplier management | ✅ Complete (signed off) |
| 5 | Purchase orders & goods receipts | ✅ Complete (signed off) |
| 6 | Invoice management | ✅ Complete (signed off) |
| 7 | Three-way matching & exceptions | ✅ Complete (signed off) |
| 8 | Approval workflow & audit history | ✅ Complete (signed off) |
| 9 | AI invoice extraction & finance assistant | ✅ Complete (signed off 2026-11-26; Claude built but not switched on, live test open) |
| 10 | Complete testing, security & UI polish | ✅ Complete (signed off 2026-11-26) |
| 11 | Cloud deployment & portfolio launch | ⏳ In progress (image, CI and Blueprint written; portfolio material done; push and deploy need approval) |

**Renumbering note:** the earlier roadmap merged demo security into "Phase 2, slices 1–6". In this numbering,
those slices are: slices 1–3 → Phase 3 (done), slice 4 → task 3.5, slice 5 → task 3.6, slice 6 → Phase 4.
Commits created before the reconciliation still say "Phase 2, slice N".

---

## Phase 1 — Project foundation ✅
Repository, Spring Boot 4.1.2 / Java 21 backend (Maven Wrapper), React + TypeScript + Vite + Tailwind frontend,
local PostgreSQL 18 (no Docker), Flyway V1 (`demo_workspaces`), health and ping endpoints, deny-by-default security,
RFC 9457 error handling, typed API client, Vite proxy, DEMO banner, system status page, unit and PostgreSQL
integration tests, README with Windows instructions.
**Done when:** PostgreSQL connects; Flyway succeeds; Spring Boot and React start and communicate; tests pass; no
committed secrets. *(Original step "Docker Compose for PostgreSQL" was replaced by the existing local PostgreSQL
installation at the developer's request.)*

## Phase 2 — System & business design
Business workflows and state transitions (incl. prohibited operations), complete ERD, REST API contracts,
security design (sessions, CSRF, isolation, maker-checker, rate limits, reset/retention), UI/UX design (incl. AI
assistant), unresolved business decisions.
**Done when:** the five design documents are internally consistent, cover the full workflow and are approved;
existing migrations/code unchanged.

## Phase 3 — Demo authentication, workspace isolation & security
3.1 Session/actor/authorization migrations (new versions only) · 3.2 demo session creation (random token,
hash-only storage, HttpOnly cookie, SameSite + CSRF, expiry and revocation) · 3.3 server-derived workspace context
· 3.4 AP_CLERK / APPROVER identities, controlled switching, backend permissions · 3.5 synthetic seed data ·
3.6 workspace reset (audit, sessions, documents, generated data) and expiry cleanup · 3.7 security tests
(expired/invalid sessions, CSRF, unauthorized operations, cross-workspace access, roles, reset isolation, misuse).
Also in scope (from the earlier roadmap): session-creation throttling and cleanup safeguards.
**Done when:** a visitor enters demo mode and gets a private workspace with seeded data; roles work; cross-workspace
access is denied; expiry is enforced; reset affects only the current workspace; security integration tests pass.

## Phase 4 — Supplier management
New migration; entity, repository, DTOs, validation, service, controller; create / view / list+search / update /
deactivate (no hard delete); frontend list, search, create, detail, edit, deactivation confirmation, loading/error
states; tests for validation, duplicates, permissions, isolation, DB behaviour and UI.
**Done when:** a visitor can create, search, edit and deactivate a synthetic supplier without reaching another
visitor's records; backend and frontend tests pass.

## Phase 5 — Purchase orders & goods receipts
PO header/lines, supplier references, quantities, prices, currency, derived totals, lifecycle; create/update draft
(add/edit/remove lines), issue, cancel, view/search; no edits to issued orders. Goods receipts against PO lines:
partial and multiple receipts, over-receipt prevention, receiving history. Frontend for both. Tests for partial
delivery, over-receipt, invalid status, concurrency, isolation.
**Done when:** a visitor can create and issue a PO, receive goods partially or fully, and view receiving history.

## Phase 6 — Invoice management
Invoice header/lines/documents, lifecycle, supplier/PO references; draft create/edit, totals and currency
validation, duplicate detection, history; document upload (size, real file type, ownership, storage abstraction for
local disk now and object storage later, no content logging); frontend list/form/detail/upload/preview/manual
review — fully usable without AI. Tests for validation, duplicates, transitions, upload security, permissions,
isolation.
**Done when:** a visitor can create an invoice manually, optionally attach a synthetic document, and manage its
lifecycle.

## Phase 7 — Three-way matching & exception management
Deterministic, versioned matching engine (supplier, lines, unbilled received quantity, unit price at 0% tolerance,
currency, totals, duplicates, missing relationships); persisted results with rule version, timestamp, tolerance
and discrepancy reason codes; exception creation, severity/blocking, investigation notes, correction and
re-matching, resolution history (no waivers without an approved policy); locking so invoices cannot double-consume
received quantity; frontend comparison, exceptions, correction workflow; tests incl. concurrency and isolation.
**Done when:** results are repeatable and explainable; blocking exceptions prevent approval; AI plays no part in
matching decisions.

## Phase 8 — Approval workflow & audit history
Approval requests and decisions with actor identities, timestamps and reasons; submit, pending list, approve,
reject (reason), invoice state updates; maker-checker (same actor never submits and approves); no repeated or
conflicting decisions; audit coverage of all finance actions incl. reset and later AI-assisted actions; frontend
approvals, audit history, payment-ready status; tests for roles, self-approval, stale decisions, audit
completeness, concurrent approvals.
**Done when:** the entire manual AP flow from supplier creation to payment-ready works in the browser; no real
payment occurs.

## Phase 9 — AI invoice extraction & finance assistant
Provider abstraction with server-side credentials, timeouts, safe retries and failure handling; text extraction,
schema-validated structured fields, confidence indicators, mandatory human review and correction, extraction
history; AI explanations of deterministic discrepancies (never changing outcomes); workspace-grounded read-only
assistant; quotas, input limits, controlled logging, sanitisation, prompt-injection defences, safe failures and a
demo fallback; frontend review and assistant screens; tests for malformed output, quotas, provider failure,
unauthorized data, corrections.
**Done when:** extraction works on supported synthetic invoices with human review, and all finance workflows still
work when AI is unavailable.

## Phase 10 — Complete testing, security & UI polish
Backend coverage review (rules, validation, constraints, transitions, authorization, isolation, concurrency);
frontend tests; Playwright E2E for the full flow incl. reset; security review (sessions, CSRF, authorization,
uploads, dependency vulnerabilities, secrets, request limits, error exposure, AI boundaries); observability and
cleanup jobs (from the earlier roadmap); UI/UX polish and accessibility; demo reliability (seed, reset, expiry,
cleanup).
**Done when:** critical E2E flows and cross-workspace tests pass, no known critical security issue remains, and the
app works on common desktop and mobile sizes.

## Phase 11 — Cloud deployment & portfolio launch
Provider review with *current* pricing/limits/sleep behaviour (frontend, Java host, managed PostgreSQL, private
object storage, AI provider); production configuration (HTTPS, env vars, DB TLS, migrations, health checks,
same-site `/api` reverse proxy, secure cookies, storage permissions, AI quotas, logging/monitoring, backups);
GitHub Actions CI/CD with a PostgreSQL service for integration tests; public demo verification; portfolio
material (README, screenshots, architecture diagram, ERD, API docs, walkthrough, descriptions, live link,
engineering decisions).
**Done when:** the deployed demo has been verified by hand, is publicly accessible, secure for demo use,
documented and linked from the portfolio.

---

## Implementation guidelines for Claude Code
For every task: (a) read CLAUDE.md, this roadmap and implementation-progress.md and inspect the repository,
(b) state intent, scope and intended files, (c) reuse before creating, (d) implement only the approved slice,
(e) run relevant checks and report actual commands/results, (f) update implementation-progress.md, (g) commit
after checking the diff for secrets, (h) ask before expanding scope, adding dependencies, destructive database
actions, pushing or deploying. Keep business rules traceable to BR/WF identifiers and flag unapproved assumptions.
