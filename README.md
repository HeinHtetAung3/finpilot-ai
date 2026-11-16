# FinPilot AI

> **DEMO PROJECT — synthetic data only.** FinPilot AI is an interactive software-engineering portfolio
> demonstration of an accounts-payable workflow. It never executes payments, contacts real suppliers
> or processes real financial data.

## Status

**Phase 1 — foundation (in progress).** No finance features are implemented yet.
See [docs/development-roadmap.md](docs/development-roadmap.md).

## Documentation

- [Project overview](docs/project-overview.md)
- [Business requirements](docs/business-requirements.md)
- [Architecture](docs/architecture.md)
- [Development roadmap](docs/development-roadmap.md)

## Repository layout

```text
backend/          Spring Boot 4 API (Java 21, Maven Wrapper)
frontend/         React + TypeScript + Vite + Tailwind SPA   (Phase 1, upcoming)
infrastructure/   Docker Compose for local PostgreSQL        (Phase 1, upcoming)
docs/             Product, business and architecture baseline
```

## Prerequisites

- Java 21 (JDK)
- Node.js 24 LTS or newer, npm
- Docker Desktop (running) — needed for PostgreSQL and Testcontainers tests
- Git

Maven does not need to be installed: use the wrapper (`./mvnw`, or `mvnw.cmd` on Windows).

## Local configuration

```bash
cp .env.example .env   # then set local values; .env is git-ignored
```

Default local ports: PostgreSQL `5433`, backend `8081`, frontend `5173`.

## Backend

```bash
cd backend
./mvnw test              # unit / slice tests
./mvnw spring-boot:run   # requires the database (available after the Compose slice)
```

Endpoints available so far:

| Endpoint | Purpose |
|---|---|
| `GET /actuator/health` | Liveness/readiness status (no internal details) |
| `GET /api/v1/system/ping` | Lightweight API connectivity check |

All other endpoints are denied until authentication is designed in Phase 2.
