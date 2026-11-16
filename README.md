# FinPilot AI

> **DEMO PROJECT — synthetic data only.** FinPilot AI is an interactive software-engineering portfolio
> demonstration of an accounts-payable (AP) workflow. It never executes payments, contacts real suppliers
> or processes real financial data.

FinPilot AI will demonstrate the AP lifecycle — supplier → purchase order → goods receipt → invoice →
deterministic three-way matching → exceptions → maker-checker approval → payment-ready status — in an
isolated per-visitor demo workspace.

## Status

**Phase 1 — foundation: complete.** Backend, frontend and database run locally and talk to each other.
No finance features exist yet. See the [development roadmap](docs/development-roadmap.md).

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
| Frontend | React 19, TypeScript 5.9, Vite 8, Tailwind CSS 4, React Router 8 |
| Quality | JUnit 5, AssertJ, Spring MockMvc, Mockito (on the classpath; used once services have collaborators to mock), Vitest, Testing Library, ESLint, Prettier |

## Repository layout

```text
backend/                 Spring Boot API (modular monolith, package com.finpilot)
  src/main/java/com/finpilot/
    config/              Cross-cutting configuration (UTC Clock)
    security/            Spring Security filter chain (deny by default)
    common/web/          Global RFC 9457 exception handling
    system/api/          GET /api/v1/system/ping
    demo/                demo_workspaces entity + repository (foundation for per-visitor isolation)
  src/main/resources/
    application.yml      Environment-driven configuration (no secrets)
    db/migration/        Flyway migrations (V1__demo_workspace_foundation.sql)
  src/test/              Unit/slice tests (*Test) and PostgreSQL integration tests (*IT)
frontend/                React SPA
  src/app/               Layout, routes, not-found page
  src/components/        Header, DEMO banner, connectivity indicator, status badge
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

Edit `.env` and replace `DB_PASSWORD` with a strong, unique value (at least 12 characters).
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

Open http://localhost:5173. The **System status** page and the header indicator show whether the
browser can reach the API and whether the backend (including PostgreSQL) is healthy.

In development the browser only talks to Vite; Vite proxies `/api/*` and `/actuator/health` to
`http://localhost:8081`, so no CORS configuration is needed.

### Endpoints available in Phase 1

| Endpoint | Access | Purpose |
|---|---|---|
| `GET /actuator/health` | public | `UP`/`DOWN` incl. database check; details hidden |
| `GET /actuator/health/liveness`, `/readiness` | public | Probes for deployment platforms |
| `GET /api/v1/system/ping` | public | API connectivity check (no database access) |
| everything else | denied (401) | Until demo-session authentication exists (Phase 2) |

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
in `_test`. They cover: Flyway V1 applied, columns/types, CHECK constraints enforced by the database,
JPA round trip, and full application startup over HTTP (health, readiness, ping, hidden actuator endpoints).

### Frontend

```powershell
cd frontend
npm test              # Vitest + Testing Library
npm run lint          # ESLint
npm run format:check  # Prettier
npm run typecheck     # tsc
npm run build         # production build to dist/
```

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

## Security notes (Phase 1)

- Deny-by-default Spring Security; only health and ping are public. CSRF protection enabled.
- No default generated user/password; no form login or HTTP Basic.
- Error responses are RFC 9457 problem JSON without stack traces or exception messages.
- Database access uses a dedicated least-privilege role; credentials only in `.env` / environment.
