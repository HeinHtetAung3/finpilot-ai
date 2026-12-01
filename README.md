# FinPilot AI

> **DEMO PROJECT — synthetic data only.** FinPilot AI is an interactive software-engineering portfolio
> demonstration of an accounts-payable (AP) workflow. It never executes payments, contacts real suppliers
> or processes real financial data.

FinPilot AI takes an invoice from a supplier all the way to **payment-ready**, the way a finance team would:
supplier → purchase order → goods receipt → invoice → **deterministic three-way matching** → exceptions →
**maker-checker approval** → payment-ready. Every visitor gets a private, temporary workspace with seeded sample
data and can act as the **AP Clerk**, the **Approver** or the **Finance Manager** to see both sides of each control.

**Live demo:** not deployed yet (Render + Neon are prepared; see [deployment](docs/deployment.md)).

![Three-way matching: an invoice billing 10 units when only 6 were received is blocked with a plain explanation](docs/images/04-three-way-matching.png)

## What it shows

| Area | What a visitor can do | What it demonstrates |
|---|---|---|
| Demo workspace | Start without registering; switch identity; reset or end the demo | Per-visitor isolation resolved on the server, rotated session and CSRF tokens, expiry and cleanup jobs |
| Procurement | Suppliers, purchase orders, goods receipts | Optimistic locking, lifecycle rules, no hard deletes, audit trail |
| Invoices | Enter an invoice, or read a sample PDF and confirm the reading | Validation of lines and totals; a document reader that only *proposes* values |
| Three-way matching | Run matching; see each line's invoiced / ordered / received / already billed | Deterministic, versioned rules (quantity, price tolerance, totals); exceptions that block submission until the data is fixed |
| Approvals | Submit as the clerk, decide as someone else | Maker-checker on the server: nobody approves their own submission; decisions need a reason to reject |
| Work queue | Dashboard and Task list of what is waiting for *you* | One set of stage rules feeds both the counts and the rows |
| Reports | Headline figures, status, matching, exceptions, approval time, weekly volume, supplier totals | Server-side aggregation; amounts per currency, never added across currencies |
| Audit | History of every change | Append-only audit written in the same transaction as the change |
| Assistant | Ask questions about the workspace | Read-only answers; it declines to take actions |

AI never decides anything: matching and approvals are rule-based and made by people. In the public demo the AI
features run in a free, deterministic demo mode; a Claude-based reader is built in but switched off.

| | |
|---|---|
| ![Dashboard](docs/images/02-dashboard.png) | ![Task list](docs/images/03-task-list.png) |
| ![Approval review](docs/images/05-approval-review.png) | ![Reports](docs/images/06-reports.png) |

More screens: [landing page](docs/images/01-landing.png), [audit history](docs/images/07-audit-history.png).
Screenshots show the dark theme (the app also has a light one) and are retaken from a running demo with
`node frontend/scripts/capture-screenshots.mjs` (add `http://localhost:5173 light` for the light theme).

## Engineering decisions

- **Modular monolith.** One Spring Boot app with a package per business area (`supplier`, `purchaseorder`,
  `goodsreceipt`, `invoice`, `matching`, `apexception`, `approval`, `audit`, `dashboard`, `ai`), each split into
  `api` / `application` / `domain` / `persistence`. No microservices, queues or caches the demo does not need.
- **Money is exact.** `BigDecimal` with fixed scale and documented rounding; amounts in different currencies are
  never added together, anywhere.
- **The workspace comes from the session, never from the client.** Every workspace-owned query filters by the
  server-resolved workspace; an isolation suite calls every `/api/v1` endpoint from a second workspace and an
  architecture test fails the build if a repository offers an unscoped lookup.
- **Security for a public demo.** `__Host-` session cookie (`HttpOnly`, `Secure`, `SameSite=Strict`), session-bound
  HMAC CSRF tokens rotated on identity switch, deny-by-default routes, role checks on the server, rate limits,
  upload validation (type sniffing, size, private storage), strict Content Security Policy, RFC 9457 errors without
  internals. Details: [security design](docs/security-design.md), [security review](docs/security-review.md).
- **The database enforces the rules too.** Flyway migrations with CHECK constraints and composite foreign keys that
  keep every relationship inside one workspace; Hibernate only validates the schema.
- **One origin in production.** One Docker image serves the React app and the API, so the cookie stays first-party
  and there is no CORS. A start-up check refuses to run without database TLS or the secure cookie.

## Architecture

```mermaid
flowchart LR
  Browser["React SPA<br/>(TypeScript, TanStack Query)"] -- "same origin: /api, cookie + CSRF header" --> API
  subgraph App["Spring Boot (one image)"]
    API["REST API<br/>Spring Security"] --> Modules["Business modules<br/>supplier · PO · receipt · invoice<br/>matching · exceptions · approval · audit"]
  end
  Modules -- "JdbcClient / JPA, Flyway" --> DB[("PostgreSQL<br/>one schema, workspace-scoped rows")]
  Modules -. "optional, off in the demo" .-> AI["Claude API<br/>(document reading)"]
```

More: [architecture](docs/architecture.md), [database design and ERDs](docs/database-design.md),
[API design](docs/api-design.md), [business workflows](docs/business-workflows.md).

## Tech stack

| Layer | Technology |
|---|---|
| Backend | Java 21, Spring Boot 4.1.2 (Web MVC, Security, Data JPA, Validation, Actuator), Maven Wrapper |
| Database | PostgreSQL 18, Flyway (14 migrations), Hibernate `ddl-auto: validate` |
| Frontend | React 19, TypeScript, Vite, Tailwind CSS 4 (light and dark themes), React Router, TanStack Query, React Hook Form + Zod |
| Tests | JUnit 5, AssertJ, MockMvc, Mockito, integration tests on real PostgreSQL; Vitest + Testing Library; Playwright (desktop and phone) |
| Delivery | Multi-stage Dockerfile (non-root JRE), GitHub Actions CI, Render Blueprint, Neon PostgreSQL |

## Tests

| Suite | Count (last full run) | What it covers |
|---|---|---|
| Backend unit and web-slice tests | 322 | Domain rules, matching, money, security filters, controllers |
| Backend integration tests (`*IT`) | 398 | Real PostgreSQL: migrations, constraints, every endpoint, cross-workspace isolation, maker-checker, audit, concurrency |
| Frontend unit tests (Vitest) | 252 | Pages, forms, navigation, accessibility basics, error handling |
| End-to-end (Playwright) | 16 | The full AP flow in a real browser on desktop and phone sizes, accessibility checks, layout at 1024 px and 320 px |

New tests are checked by breaking the guarded code on purpose and confirming the test fails.
Progress and verified results are kept in [implementation progress](docs/implementation-progress.md).

## Run it locally (Windows)

Prerequisites: **JDK 21**, **Node.js 24 LTS**, **PostgreSQL 18** on port 5432, **Git**. Maven and Docker are not
required.

1. **Configuration.** `Copy-Item .env.example .env`, then set `DB_PASSWORD` (12+ characters) and `CSRF_SECRET`
   (at least 32 random bytes; the backend refuses to start without it). One way to generate it:

   ```powershell
   $b = New-Object byte[] 48; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
   ```

   `.env` is git-ignored; never commit it.
2. **Databases (once).** Creates only the least-privilege `finpilot_app` role and the `finpilot_dev` and
   `finpilot_test` databases; it never drops anything. `psql` asks for the PostgreSQL administrator password.

   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\db\setup-local-databases.ps1
   ```

3. **Frontend dependencies:** `cd frontend; npm install`
4. **Run** in two terminals:

   ```powershell
   cd backend; .\mvnw.cmd spring-boot:run      # API on http://localhost:8081, migrates finpilot_dev
   ```

   ```powershell
   cd frontend; npm run dev                     # app on http://localhost:5173 (proxies /api to 8081)
   ```

5. Open http://localhost:5173 and choose **Try Interactive Demo**. Use the profile menu (top right) to switch
   identity or theme, and **End demo** when you are done.

**Tests:**

```powershell
cd backend; .\mvnw.cmd verify       # unit + integration tests; wipes and re-migrates finpilot_test only
```

```powershell
cd frontend; npm run lint; npm run typecheck; npm test; npm run e2e
```

The integration and end-to-end tests share `finpilot_test`, so run them one after the other, not at the same time.

## Repository layout

```text
backend/     Spring Boot API: one package per business module (api / application / domain / persistence / seed)
frontend/    React app: features/<area> pages, components/ui shared components, e2e/ Playwright tests
docs/        Requirements, architecture, database, API, security, UI design, deployment, progress log
scripts/db/  One-time local PostgreSQL setup
Dockerfile   Production image (app + API on one origin)
render.yaml  Render Blueprint
```

## Documentation

[Project overview](docs/project-overview.md) · [Business requirements](docs/business-requirements.md) ·
[Architecture](docs/architecture.md) · [Development roadmap](docs/development-roadmap.md) ·
[Interview walkthrough](docs/portfolio-walkthrough.md)
