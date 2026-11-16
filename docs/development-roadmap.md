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

## Phase 2 — Backend and database foundation
- Finalize ERD, status transitions, validation, API conventions, exception handling.
- Implement workspace context, secure session resolution, role authorization and base repository scoping.
- Add migration constraints, composite relations and backend isolation integration tests.
**Done when:** cross-workspace requests are blocked even with guessed IDs; migrations are reproducible.

## Phase 3 — Interactive demo environment
- Demo creation, per-visitor workspace provisioning, synthetic seed records, session expiration and reset.
- Separate demo clerk and approver actor identities with server-enforced permissions.
- Apply session creation throttling and cleanup safeguards.
**Done when:** two visitors can operate without interfering; reset is scoped and repeatable.

## Phase 4 — Core finance workflows
Build incrementally, with tests after each slice:
1. Suppliers.
2. Purchase orders and line items.
3. Receipts and cumulative quantity validation.
4. Invoices and document metadata/manual entry.
5. Matching rules, discrepancy codes and exception lifecycle.
6. Submit / approve / reject with separation of duties.
7. Audit trail and payment-ready status only.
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
