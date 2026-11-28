# FinPilot AI

> **DEMO PROJECT — synthetic data only.** FinPilot AI is an interactive software-engineering portfolio
> demonstration of an accounts-payable (AP) workflow. It never executes payments, contacts real suppliers
> or processes real financial data.

FinPilot AI will demonstrate the AP lifecycle — supplier → purchase order → goods receipt → invoice →
deterministic three-way matching → exceptions → maker-checker approval → payment-ready status — in an
isolated per-visitor demo workspace.

## Status

**Phase 1 — foundation: complete.**
**Phase 2 — design: complete.** **Phase 3 — demo security: complete.** **Phase 4 — suppliers: implemented**
(API and screens; awaiting sign-off): visitors start a private demo without registration and can act
as the AP Clerk, the Approver or the Finance Manager; every action is audited. No finance features
exist yet. See the [development roadmap](docs/development-roadmap.md) and the
[Phase 2 implementation plan](docs/phase-2-implementation-plan.md).

## Documentation

- [Project overview](docs/project-overview.md)
- [Business requirements](docs/business-requirements.md)
- [Architecture](docs/architecture.md)
- [Development roadmap](docs/development-roadmap.md)

## Tech stack

| Layer | Technology |
|---|---|
| Backend | Java 21, Spring Boot 4.1.2 (Web MVC, Security, Data JPA, Validation, Actuator), Maven Wrapper |
| Database | PostgreSQL 18, Flyway migrations, Hibernate `ddl-auto: validate` |
| Frontend | React 19, TypeScript 5.9, Vite 8, Tailwind CSS 4, React Router 8, TanStack Query 5, React Hook Form 7 + Zod 4 |
| Quality | JUnit 5, AssertJ, Spring MockMvc, Mockito (mocks the session lookup and services in web-layer tests), Vitest, Testing Library, ESLint, Prettier |

## Repository layout

```text
backend/                 Spring Boot API (modular monolith, package com.finpilot)
  src/main/java/com/finpilot/
    config/              Cross-cutting configuration (UTC Clock, demo settings)
    security/            Filter chain, session-cookie authentication, HMAC CSRF tokens
    common/              Error model (RFC 9457 + codes), request ids, rate limiter, sequences, idempotency
    system/api/          GET /api/v1/system/ping
    demo/                Demo workspaces, identities, sessions and the synthetic seed framework (demo/seed)
    supplier/            Supplier management (api / application / domain / persistence / seed)
  src/main/resources/
    application.yml      Environment-driven configuration (no secrets)
    db/migration/        Flyway migrations (V1 workspaces, V2 identities and sessions, V3 audit/sequences/idempotency)
    audit/               Append-only audit trail service
  src/test/              Unit/slice tests (*Test) and PostgreSQL integration tests (*IT)
frontend/                React SPA
  src/app/               Layout, routes, not-found page
  src/components/        Header, DEMO banner, connectivity indicator, status badge
  src/features/session/  Landing page, session provider, route guard, workspace home and settings
  src/features/suppliers/ Supplier list, detail, create/edit forms, API calls and query hooks
  src/features/system/   System status page, API calls, status hook
  src/lib/apiClient.ts   Typed fetch wrapper (timeouts, ApiError / NetworkError)
  src/types/             API response types
scripts/db/              One-time local PostgreSQL setup (role + databases)
docs/                    Product, business and architecture baseline
```

## Prerequisites (Windows)

- **JDK 21** (`java -version`)
- **Node.js 24 LTS** or newer with npm (`node -v`)
- **PostgreSQL 18** running locally on port **5432** (Windows service `postgresql-x64-18`)
- **Git**

Maven does not need to be installed — use the Maven Wrapper (`mvnw.cmd`). Docker is not required.

Ports: PostgreSQL `5432`, Spring Boot `8081`, Vite `5173`.

## First-time setup (Windows PowerShell)

### 1. Create your local `.env`

```powershell
Copy-Item .env.example .env
```

Edit `.env`:

- `DB_PASSWORD`: a strong, unique value (at least 12 characters).
- `CSRF_SECRET`: at least 32 random bytes. The backend **refuses to start** without it or with the
  placeholder. Generate one with:

  ```powershell
  $b = New-Object byte[] 48; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
  ```

`.env` is git-ignored; never commit it. Both the backend and the database setup script read it.

### 2. Create the database role and databases (once)

This creates **only** the `finpilot_app` role (least privilege: no superuser / createdb / createrole) and
the `finpilot_dev` and `finpilot_test` databases. It is idempotent and never drops anything.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\db\setup-local-databases.ps1
```

`psql` prompts for the **PostgreSQL administrator** (`postgres`) password — type it into the terminal only.
Options: `-AdminUser <name>`, `-PsqlPath "C:\Program Files\PostgreSQL\18\bin\psql.exe"`.

Verify the app role can connect (prompts for the `DB_PASSWORD` value from `.env`):

```powershell
& "C:\Program Files\PostgreSQL\18\bin\psql.exe" -h localhost -p 5432 -U finpilot_app -d finpilot_dev -c "select current_user, current_database();"
```

### 3. Install frontend dependencies

```powershell
cd frontend
npm install
```

## Running locally

Use two terminals.

**Terminal 1 — backend (http://localhost:8081):**

```powershell
cd backend
.\mvnw.cmd spring-boot:run
```

On startup Flyway applies any pending migrations to `finpilot_dev`, then Hibernate validates the entity
mappings against the schema. Look for `Started FinPilotApplication` in the log.

**Terminal 2 — frontend (http://localhost:5173):**

```powershell
cd frontend
npm run dev
```

Open http://localhost:5173 and click **Try the demo**. You land in your private workspace as the AP Clerk;
use **Acting as** in the header to switch identity, **Suppliers** to browse and manage the seeded vendors,
and **Settings** to reset or end the demo.
A background job (every 10 minutes) expires demos after 4 hours and deletes them one hour later. **System status** (`/system-status`) shows whether the
browser can reach the API and whether the backend (including PostgreSQL) is healthy.

In development the browser only talks to Vite; Vite proxies `/api/*` and `/actuator/health` to
`http://localhost:8081`, so no CORS configuration is needed.

### Endpoints available so far

| Endpoint | Access | Purpose |
|---|---|---|
| `GET /actuator/health` | public | `UP`/`DOWN` incl. database check; details hidden |
| `GET /actuator/health/liveness`, `/readiness` | public | Probes for deployment platforms |
| `GET /api/v1/system/ping` | public | API connectivity check (no database access) |
| `POST /api/v1/demo/sessions` | public | Start a demo: private workspace, 3 identities, HttpOnly session cookie |
| `GET /api/v1/demo/session` | session | Current identity, available identities, expiry, CSRF token |
| `PUT /api/v1/demo/session/actor` | session + CSRF | Switch identity (rotates session cookie and CSRF token) |
| `DELETE /api/v1/demo/session` | session + CSRF | End the demo (workspace is expired and later deleted) |
| `POST /api/v1/demo/workspace/reset` | session + CSRF | Body `{"confirmation":"RESET"}`: fresh seeded workspace, same identity, rotated cookie (10/h) |
| `GET /api/v1/suppliers?status=&q=&page=&size=&sort=` | session | Paged supplier list (search code/name; sort `name`, `supplierCode`, `createdAt`) |
| `POST /api/v1/suppliers` | AP clerk + CSRF | Create (`409 DUPLICATE_SUPPLIER_CODE` if the code exists in your workspace) |
| `GET /api/v1/suppliers/{id}` | session | Supplier detail |
| `PUT /api/v1/suppliers/{id}` | AP clerk + CSRF | Update (send the current `version`; stale → `409 VERSION_CONFLICT`) |
| `POST /api/v1/suppliers/{id}/deactivate`, `/reactivate` | AP clerk + CSRF | Lifecycle (no hard delete) |
| other `/api/v1/**` | session | 401 without a valid session |
| anything else | denied | Deny by default |

State-changing requests must send the `X-CSRF-Token` header returned in the session JSON.
Contracts: [docs/api-design.md](docs/api-design.md). Security model: [docs/security-design.md](docs/security-design.md).

Quick check:

```powershell
curl.exe http://localhost:8081/actuator/health
curl.exe http://localhost:5173/api/v1/system/ping
```

## Tests

### Backend

```powershell
cd backend
.\mvnw.cmd test     # fast unit + web-slice tests, no database needed
.\mvnw.cmd verify   # also runs PostgreSQL integration tests (*IT) against finpilot_test
```

Integration tests use the **real** local PostgreSQL (no in-memory substitute). Each run **wipes and
re-migrates** `finpilot_test` from empty; a guard refuses to clean any database whose name does not end
in `_test`. They cover: all Flyway migrations applied, columns/types, CHECK and composite-FK constraints
enforced by the database, JPA round trip, full application startup over HTTP, and the demo session lifecycle
(cookie attributes, hash-only storage, CSRF, identity switching with token rotation, expiry, ending a demo,
cross-workspace identity switching denied, rate limit and capacity cap), role-based method security,
append-only and transactional audit, concurrent document numbering and idempotency-key replay.
An architecture test fails the build if a workspace-owned repository exposes unscoped lookups or an API record
contains a `workspaceId`.

**Workspace isolation suite** (`com.finpilot.isolation`): every `/api/v1` endpoint is listed in
`IsolationEndpointCatalog` with attacks by visitor B against visitor A; each attack must return the expected status,
leak none of A's identifiers and leave A's data byte-for-byte unchanged. A completeness test fails if a new endpoint
is not catalogued, and a schema test checks every workspace-owned table's foreign keys and indexes in PostgreSQL.

### Frontend

```powershell
cd frontend
npm test              # Vitest + Testing Library
npm run lint          # ESLint
npm run format:check  # Prettier
npm run typecheck     # tsc
npm run build         # production build to dist/
npm run e2e           # Playwright end-to-end tests (see below)
```

**End-to-end tests** (`frontend/e2e`, Playwright with Chromium): the full accounts payable flow (blocked invoice →
receipt → re-match → submit → approve → payment-ready), the approver/clerk split, workspace reset, two visitors who
never see each other's data, the assistant, the dashboard period, the reports, every main page on a phone-sized
screen without sideways scrolling, and a structural accessibility check of every screen on desktop and tablet (one
`h1`, a main landmark, no skipped heading levels, named controls, alt text, unique ids, no sideways scrolling) plus a
keyboard-only walk with a visible focus on every stop.
Playwright starts its **own** backend on port 8082 against the disposable `finpilot_test` database and serves a
**production build** of the frontend (`vite build` into `frontend/dist-e2e`, then `vite preview`) on port 5174, so the
development servers, `dist` and `finpilot_dev` are not touched. (The Vite dev server, which transforms modules on
request, occasionally stopped without any message under two test browsers on Windows.) Do not run it while the backend integration
tests run (they wipe `finpilot_test`), and run only one end-to-end run at a time (two runs fight over the same ports
and database). First time only: `npx playwright install chromium`.

## Configuration

All configuration comes from environment variables or the git-ignored `.env` file (see
[.env.example](.env.example)). The backend imports `.env` from the repository root or the current
directory via `spring.config.import`; real environment variables take precedence.

| Variable | Default | Used by |
|---|---|---|
| `DB_HOST` / `DB_PORT` | `localhost` / `5432` | backend, setup script |
| `DB_NAME` | `finpilot_dev` | backend |
| `DB_TEST_NAME` | `finpilot_test` | integration tests |
| `DB_USERNAME` | `finpilot_app` | backend |
| `DB_PASSWORD` | *(none — required)* | backend, setup script |
| `SERVER_PORT` | `8081` | backend |
| `FINPILOT_API_ORIGIN` | `http://localhost:8081` | Vite dev proxy |

## Troubleshooting

- **`password authentication failed for user "finpilot_app"`** — `.env` and the database disagree.
  Re-run the setup script; it re-applies the password from `.env`.
- **Port 8081 or 5173 already in use** — find the process with
  `Get-NetTCPConnection -LocalPort 8081 -State Listen` and stop it, or change `SERVER_PORT` /
  Vite's `server.port`.
- **Header shows "API offline"** — the backend is not running or failed to start; check its terminal.

## Security notes

- Deny-by-default Spring Security; only health, ping and "start demo" are public.
- Demo sessions: opaque 256-bit random token in an `HttpOnly`, `SameSite=Strict` cookie; PostgreSQL stores
  only its SHA-256 hash. Idle timeout 60 min, absolute lifetime 4 h.
- The workspace and identity come only from the server-side session — never from request data.
- CSRF: session-bound HMAC token in `X-CSRF-Token`, held in memory by the SPA (never in storage).
- Fetch Metadata check: state-changing requests marked `cross-site`/`same-site` by the browser are rejected.
- Rate limits: starting demos (per client IP), state-changing requests (per session), global workspace cap.
- Role checks with `@PreAuthorize`; workspace-owned repositories only offer workspace-scoped lookups, enforced
  by an architecture test.
- Append-only audit trail (database trigger blocks updates), written in the same transaction as the change.
- Every response has a server-generated `X-Request-Id`, also in error bodies, audit rows and log lines.
- No default generated user/password; no form login or HTTP Basic.
- Error responses are RFC 9457 problem JSON without stack traces or exception messages.
- Database access uses a dedicated least-privilege role; credentials only in `.env` / environment.
