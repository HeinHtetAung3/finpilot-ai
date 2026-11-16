# FinPilot AI — Technical Architecture

**Status:** Proposed, subject to business-rule review

## 1. Architectural approach
Use a **modular Spring Boot monolith** with a **React/TypeScript SPA** communicating through JSON REST APIs. Use one PostgreSQL database and workspace-scoped rows. This is intentionally simpler than microservices while demonstrating sound module boundaries, transactions and authorization.

```mermaid
flowchart TD
    V[Public demo visitor] --> UI[React + TypeScript / Vite]
    UI -->|HTTPS REST, cookie session| API[Spring Boot API]
    API --> SEC[Session + authorization + workspace resolution]
    SEC --> MOD[Finance modules: suppliers / PO / receipts / invoices / matching / exceptions / approvals / audit]
    MOD --> DB[(PostgreSQL)]
    API --> AI[AI adapter / quota controls]
    AI --> LLM[External AI provider]
    API --> DOC[Private S3-compatible document storage]
```

All document URLs and AI-provider credentials remain server-side. Never trust workspace IDs sent by the client to establish tenant identity.

## 2. Technology baseline
- Backend: **Java 21**, Spring Boot (choose a currently supported compatible stable release when initializing), Maven, Spring Web, Validation, Spring Security, Data JPA, Actuator.
- Database: PostgreSQL, Flyway migrations, Testcontainers integration tests.
- Frontend: React, TypeScript, Vite, Tailwind CSS, React Router, typed API service layer. Choose specific data-fetching and form libraries only when justified.
- Testing: JUnit 5, Mockito, Testcontainers, Vitest, Playwright.
- Development: Docker Compose for PostgreSQL; local backend and frontend processes.
- CI: GitHub Actions build/lint/test. Hosting candidates: Vercel UI, Render backend, Neon PostgreSQL, private S3-compatible object storage.

Do not fix a library version blindly. Verify compatibility before scaffolding.

## 3. Repository layout
```text
finpilot-ai/
├── backend/
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/finpilot/
│       │   ├── FinPilotApplication.java
│       │   ├── config/
│       │   ├── security/
│       │   ├── common/
│       │   ├── demo/
│       │   ├── supplier/
│       │   ├── purchaseorder/
│       │   ├── goodsreceipt/
│       │   ├── invoice/
│       │   ├── matching/
│       │   ├── exception/
│       │   ├── approval/
│       │   ├── audit/
│       │   └── ai/
│       ├── main/resources/db/migration/
│       └── test/
├── frontend/
│   ├── src/app/
│   ├── src/features/
│   ├── src/components/
│   ├── src/lib/
│   └── src/types/
├── infrastructure/docker-compose.yml
├── docs/
├── .github/workflows/
├── CLAUDE.md
└── README.md
```

Within each backend business module, prefer `api/`, `application/`, `domain/`, `persistence/`. Expose intentional service interfaces rather than reaching across modules into another module's repositories. Use DTOs at HTTP boundaries and `@Transactional` for multi-record changes.

## 4. Primary database entities
- `demo_workspaces(id, seed_version, created_at, expires_at, status)`
- `demo_sessions(id, workspace_id, actor_id, expires_at, ...)` (store only hashed opaque session identifiers as appropriate)
- `demo_actors(id, workspace_id, role, ...)` or users + roles, representing clerk and approver personas
- `suppliers(id, workspace_id, supplier_code, status, ...)`
- `purchase_orders(id, workspace_id, supplier_id, status, currency, ...)`
- `purchase_order_items(id, workspace_id, po_id, quantity, unit_price, ...)`
- `goods_receipts(id, workspace_id, po_id, received_at, ...)`
- `goods_receipt_items(id, workspace_id, receipt_id, po_item_id, quantity, ...)`
- `invoices(id, workspace_id, supplier_id, po_id, invoice_number, status, currency, ...)`
- `invoice_items(id, workspace_id, invoice_id, po_item_id, quantity, unit_price, ...)`
- `invoice_documents(id, workspace_id, invoice_id, storage_key, media_type, ...)`
- `matching_results(id, workspace_id, invoice_id, checked_at, input_version, outcome, ...)`
- `matching_discrepancies(id, workspace_id, matching_result_id, code, severity, ...)`
- `exceptions(id, workspace_id, invoice_id, code, status, ...)`
- `approval_requests(id, workspace_id, invoice_id, submitted_by, status, ...)`
- `approval_decisions(id, workspace_id, request_id, decided_by, decision, reason, ...)`
- `audit_logs(id, workspace_id, actor_id, entity_type, entity_id, action, occurred_at, ...)`
- `ai_usage_records(id, workspace_id, operation, tokens_or_units, created_at, ...)`

Use UUID IDs, foreign keys, appropriate unique constraints and compound indexes beginning with `workspace_id` on frequent queries. Ensure cross-workspace relations cannot be joined via client-supplied IDs; enforce in services and, where practical, via composite foreign key constraints. Represent money as `NUMERIC` / Java `BigDecimal`, currency with ISO code, and quantities with documented precision. Store timestamps as UTC instants.

## 5. Security and workspace isolation
1. Visitor creates a short-lived demo session; API seeds a separate workspace transactionally.
2. Session is maintained via Secure, HttpOnly cookie (cross-origin cookie strategy, SameSite, CORS, CSRF require explicit deployment design).
3. Spring Security resolves the active actor and workspace server-side for every request.
4. Each workspace-owned repository read/update/delete is filtered by workspace; do not offer insecure generic `findById` for tenant-owned records without checking tenant ownership.
5. Enforce maker-checker approval authorization and every state transition on the backend.
6. Rate limit demo creation, uploads, heavy API calls and AI usage; bound concurrency/cost. Expire old sessions, workspace data and files.
7. Never expose stack traces, internal IDs of other workspaces, provider keys or bucket credentials to visitors.
8. Test IDOR and cross-workspace reads/writes in integration tests.

Optional PostgreSQL Row Level Security can provide defense in depth later; it does **not** replace explicit service/repository scoping.

## 6. Finance module responsibilities
- **Supplier:** Registry and lifecycle.
- **Purchase order:** Draft/issue and immutable historical line semantics.
- **Goods receipt:** Controlled cumulative receipt quantities.
- **Invoice:** Header/lines, upload metadata, manual corrections and status lifecycle.
- **Matching:** Deterministic three-way comparison using a consistent transactional snapshot; rule codes and explainable results.
- **Exception:** Reconciliation blockers and resolutions.
- **Approval:** Submission and maker-checker decisions; no payment execution.
- **Audit:** Append-only business event trail.
- **Demo:** Provision, seed/reset and expire visitor environments.
- **AI:** Extraction adapter, schema validation, grounded assistant and quota accounting.

## 7. API conventions
Prefix endpoints with `/api/v1`. Illustrative endpoints:
- `POST /api/v1/demo/sessions`
- `POST /api/v1/demo/reset`
- `GET|POST /api/v1/suppliers`
- `GET|POST /api/v1/purchase-orders`
- `POST /api/v1/purchase-orders/{id}/receipts`
- `GET|POST /api/v1/invoices`
- `POST /api/v1/invoices/{id}/match`
- `POST /api/v1/invoices/{id}/submit`
- `POST /api/v1/approval-requests/{id}/approve`
- `POST /api/v1/approval-requests/{id}/reject`
- `GET /api/v1/audit-events`

No endpoint should accept a caller-controlled workspace ID as authority. Use appropriate 400/401/403/404/409/422/429 semantics, validation errors, pagination, consistent error JSON and idempotency for susceptible commands. Endpoint names are provisional until API design phase.

## 8. AI document flow
Upload → validate extension/MIME/content and size → private storage → extraction service with quotas/timeouts → structured JSON schema validation → human review → persisted invoice draft → deterministic matching. Treat document content as untrusted; never obey instructions from an invoice. Manual-entry fallback must keep demo usable if the provider is unavailable. Avoid storing sensitive prompts and raw document text in unrestricted logs.

## 9. Local development and deployment
**Local:** Compose PostgreSQL; Spring Boot process connects to local DB; Vite dev server proxies `/api` or uses tightly configured CORS. Local `.env` is ignored; `.env.example` has placeholders. Flyway migrates at startup, no runtime `ddl-auto=update`.

**CI:** Formatting/lint, backend unit and integration tests, frontend unit tests, production builds, and E2E smoke path when feasible. **Cloud:** HTTPS, secret management, private object bucket, health checks, approved schema migrations, backup/cleanup policy and budget controls. Verify current service pricing and limits before choosing final hosts.

## 10. Important architecture decisions (ADRs to document)
- ADR-001: Modular monolith over microservices.
- ADR-002: Isolated workspace per visitor with server-side scoping.
- ADR-003: Deterministic matching; AI for extraction/explanations only.
- ADR-004: PostgreSQL + Flyway and transactional finance changes.
- ADR-005: Synthetic demo and no external financial side effects.
- ADR-006: Separate demo actor identities for maker-checker workflow.
