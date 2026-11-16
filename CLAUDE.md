# Claude Code Instructions — FinPilot AI

## Read first
Before planning or editing code, read:
- `docs/project-overview.md`
- `docs/business-requirements.md`
- `docs/architecture.md`
- `docs/development-roadmap.md`

Treat these as the product baseline. If they conflict, **stop, identify the conflict, and propose a resolution** before implementing affected behavior. Business rules marked as proposed require confirmation before that feature is implemented.

## Mission
Build a public, interactive, technically credible **portfolio demonstration** of an accounts payable workflow using synthetic data only. Help the developer understand and explain architecture and tradeoffs.

## Stack and constraints
Java 21, compatible supported Spring Boot, Spring Security, JPA, PostgreSQL, Flyway, React, TypeScript, Vite, Tailwind CSS, Docker Compose, Maven, JUnit/Mockito/Testcontainers, Vitest/Playwright. Use modular monolith; no speculative microservices, Redis, Kafka or Kubernetes. Verify installed tools and compatible dependency versions.

## Mandatory engineering rules
1. **Small increments:** Plan → implement → verify → summarize. Do not scaffold the entire product in one go.
2. **Business correctness:** Deterministic matching; no AI-decided approvals. Use `BigDecimal` for money, documented currency/rounding and transactions for finance state changes.
3. **Demo isolation:** Server-resolved workspace on every workspace-owned read/write; test cross-workspace access and relationships. Never trust tenant IDs from clients.
4. **Security:** Server-side role checks, maker-checker separation, protected cookies, CSRF/CORS design, input/file validation, no leaked secrets or unrestricted uploaded files.
5. **Demo safety:** Synthetic financial data only. No payments, real supplier communications or irreversible external side effects.
6. **Code organization:** Feature/module boundaries; API DTOs; service and domain rules; persistence layer; Flyway migrations. No direct JPA entity exposure.
7. **Testing:** Add relevant unit/integration/UI tests with each meaningful slice. Report only tests actually run.
8. **Secrets:** No credentials in source, logs, example configs or commits. Update `.env.example` with placeholders only.
9. **Authorization:** Ask approval before destructive steps, dependency installation or adding significant infrastructure. Do not push to GitHub without approval.
10. **Explain:** At task completion show changed files, decisions, commands/results, open issues and a short walkthrough useful for interviews.

## Current milestone
**Phase 1: foundation only.** Set up repo, Spring Boot, frontend, PostgreSQL Compose, Flyway initial schema, health-check, basic connectivity and tests. Do **not** implement finance modules, AI extraction or a mock dashboard presented as complete.

## Workflow for each interaction
1. Read relevant docs and inspect repo state.
2. State the next small scoped task and acceptance criteria.
3. Identify ambiguities and propose minimal decisions.
4. Change only needed files.
5. Run relevant tests/builds where environment permits.
6. Summarize actual verification and next milestone; never claim unrun checks passed.
