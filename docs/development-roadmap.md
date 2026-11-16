# FinPilot AI — Development Roadmap

**Working principle:** Plan → implement one milestone → test → review → commit. No big-bang code generation.

## Phase 1 — Project foundation
**Objective:** Run local frontend, backend and database with consistent documentation.
1. Verify Git, Java 21, Maven or Maven Wrapper, Node LTS, Docker and Claude Code.
2. Initialize a monorepo, `.gitignore`, `.env.example` and root README.
3. Scaffold Java/Spring Boot API with validation, security, actuator and tests using compatible dependencies.
4. Scaffold React/TypeScript/Vite/Tailwind frontend with a small app shell.
5. Define Docker Compose for local PostgreSQL and configuration from environment variables.
6. Add initial Flyway migration (`demo_workspaces` and minimum supporting structures only).
7. Implement safe health endpoint, API connectivity check and smoke tests.
8. Run builds and tests, document commands and commit a clean baseline.
**Done when:** PostgreSQL starts; Flyway succeeds; Spring Boot starts and responds; React starts; frontend communicates with backend; tests pass; no committed secrets.

## Phase 2 — Design, demo security and first feature
*Updated after the Phase 2 design review: demo sessions, seed and reset (originally Phase 3) moved here.*
Design documents: [business-workflows](business-workflows.md), [database-design](database-design.md),
[security-design](security-design.md), [api-design](api-design.md), [ui-design](ui-design.md),
[phase-2-implementation-plan](phase-2-implementation-plan.md).
1. Demo sessions and actors (opaque hashed tokens, HttpOnly cookie, CSRF, identity switching).
2. Workspace context, role authorization, scoped repositories and audit foundation.
3. Workspace isolation test harness.
4. Synthetic seed framework.
5. Workspace reset and expiry cleanup.
6. Supplier management end-to-end (first complete business feature).
**Done when:** two visitors can operate without interfering; cross-workspace requests are blocked even with guessed IDs; reset is scoped and repeatable; suppliers work end-to-end.

## Phase 3 — (merged into Phase 2)
Demo environment work now lives in Phase 2 slices 1–5.

## Phase 4 — Core finance workflows
Build incrementally, with tests after each slice (suppliers are delivered in Phase 2, slice 6):
1. Purchase orders and line items.
2. Receipts and cumulative quantity validation.
3. Invoices and document metadata/manual entry.
4. Matching rules, discrepancy codes and exception lifecycle.
5. Submit / approve / reject with separation of duties.
6. Audit events for every finance action and payment-ready status only.
**Done when:** happy path and mismatch scenarios pass API integration tests.

## Phase 5 — Frontend experience
- Navigation, dashboard, supplier/PO/receipt/invoice screens, matching/exception/approval review, audit view, reset UX.
- Responsive design, loading/empty/error states, accessible forms and typed API boundaries.
**Done when:** new visitor completes end-to-end workflow through the browser without manual API calls.

## Phase 6 — AI capabilities
- PDF/image extraction with schema validation and human review.
- Controlled AI-generated discrepancy explanations.
- Authorized-data grounded finance assistant.
- Quotas, timeouts, provider failure fallback and injection-resistant document handling.
**Done when:** extraction/assistant enhance the demo but are not required for finance correctness.

## Phase 7 — Security and reliability
- Unit, integration, E2E, authorization, workspace isolation, document validation, concurrency and reset tests.
- Dependency checks, error handling, observability, cleanup jobs, AI cost controls.
**Done when:** release checklist passes and demo abuse/cost risks are acceptably bounded.

## Phase 8 — Public release and portfolio
- Configure cloud frontend/API/DB/object storage and secrets; HTTPS/CORS/cookie strategy.
- CI/CD release workflow, basic monitoring and demo reset/expiry maintenance.
- Publish live demo, GitHub README, diagram/ERD/API docs and short walkthrough.
**Done when:** an unrelated visitor can open the link, complete core flow and inspect code.

## Implementation guidelines for Claude Code
For every task: (a) state intent and scope, (b) show intended files, (c) implement only agreed slice, (d) run relevant checks, (e) report actual commands/results and blockers, (f) ask before expanding scope. Keep business rules traceable to BR identifiers. Flag unapproved business assumptions rather than silently inventing them.
