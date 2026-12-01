# Deployment (Phase 11)

How FinPilot AI runs in public. Decisions (your answers, 2026-11-26 and 2026-11-28):

| Topic | Decision |
|---|---|
| Hosting | **Render** web service (Docker) for the app and API, **Neon** for PostgreSQL |
| Repository | Public GitHub repository |
| Address | The host's free address (`<name>.onrender.com`) |
| Documents | The service's own disk; on Render's free tier it is emptied on every restart, deploy or sleep. Older documents then show as unavailable (already handled); workspaces only last hours anyway. |
| AI | Off (demo reader, fixed wording, keyword rules). Turning Claude on needs a key, a budget and your approval. |

Free-tier facts to re-check when the accounts are created (they change): Render free web services sleep after about
15 minutes without traffic and take up to a minute to wake; 512 MB memory. Neon free: a small compute that suspends
when idle, about 0.5 GB storage, TLS required.

## One image, one origin

`Dockerfile` (repository root) builds the React app (`node:24.22.3-alpine`), puts it into the Spring Boot jar
(`eclipse-temurin:21.0.13_9-jdk-alpine`) and runs it on a JRE as a non-root user (`eclipse-temurin:21.0.13_9-jre-alpine`).
Spring Boot serves the app and `/api` from the same address (`SinglePageAppConfig`), so the session cookie stays
first-party and `SameSite=Strict`, there is no CORS, and the CSRF design is unchanged. The app's pages get their own
Content Security Policy; the API keeps its strict one.

## Start-up safety check

`ProductionSafetyCheck` (prod profile only) stops the start when `DATABASE_URL` has no `sslmode=require`
(`verify-ca`, `verify-full`) or the cookie is not the Secure `__Host-` one. It is a `BeanFactoryPostProcessor`, so it
runs before the connection pool or Flyway exist. Found on 2026-11-30: as an ordinary bean it ran after Flyway had
already connected, so a wrong URL would have sent the database password unencrypted before the refusal.
`ProductionStartupTest` starts the real application with the prod profile and an unencrypted URL pointing at a closed
port: the old version failed it with "Connection to 127.0.0.1:1 refused", the fix with the safety message.

## Environment variables (set in the hosting dashboard, never in the repository)

| Variable | Value | Notes |
|---|---|---|
| `DATABASE_URL` | `jdbc:postgresql://<neon-host>/<db>?sslmode=require` | Required. Without `sslmode=require` (or `verify-full`) the app refuses to start (`ProductionSafetyCheck`). |
| `DB_USERNAME`, `DB_PASSWORD` | From Neon | Required. |
| `CSRF_SECRET` | 32+ random bytes, e.g. `openssl rand -base64 48` | Required; startup fails without it. |
| `SPRING_PROFILES_ACTIVE` | `prod` | Set by the image. |
| `PORT` | Set by Render | The image defaults to 8080. |
| `CLIENT_IP_SOURCE`, `CLIENT_IP_TRUSTED_PROXIES` | `forwarded-for`, `1` (defaults in `prod`) | See "Visitor address" below. |
| `DB_POOL_SIZE` | `5` (default) | Keep small on a free database. |

The `prod` profile (`application-prod.yml`) also sets the `__Host-fp_session` cookie with `Secure`, graceful shutdown
and the document folder `/app/var/documents`.

## Visitor address

The "demos per address per hour" limit needs the visitor's address. Behind Render's proxy the socket address is the
proxy, the same for everyone, so `ClientAddresses` reads `X-Forwarded-For` **from the right**, skipping
`CLIENT_IP_TRUSTED_PROXIES` entries (default 1: the entry Render appended). Anything a visitor writes into that
header is further left and ignored. Spring's generic forwarded-header support is not used because it trusts the
leftmost entry. Render does not document its proxy chain, so this is checked on the live service (below).

## Run the image locally

```powershell
docker build -t finpilot:local .
docker run --rm -p 8090:8080 `
  -e DATABASE_URL="jdbc:postgresql://host.docker.internal:5432/finpilot_test?sslmode=require" `
  -e DB_USERNAME=finpilot_app -e DB_PASSWORD=<from your .env> -e CSRF_SECRET=<32+ bytes> `
  -e CLIENT_IP_SOURCE=remote-address `
  finpilot:local
```

Then open http://localhost:8090. Note: the `__Host-` cookie is `Secure`, which browsers accept on `http://localhost`
only (Chrome and Firefox treat localhost as secure). The local PostgreSQL must accept TLS for `sslmode=require`; if
it does not, the safety check stops the start, as intended.

## Continuous integration (slice 11.2)

`.github/workflows/ci.yml` runs on every push and pull request, with read-only repository permissions and every
third-party action pinned to a commit SHA:

| Job | What it runs |
|---|---|
| Backend | `./mvnw verify`: all unit (`*Test`) and integration (`*IT`) tests on a PostgreSQL 18.6 service container |
| Frontend | `npm ci`, lint, type-check, Vitest, production build; `npm audit --omit=dev --audit-level=high` fails the run on high or critical findings in shipped code, and the full `npm audit` (development tools included) is reported as a warning without failing (decision 2026-12-01) |
| End-to-end | Playwright (desktop and phone projects) against its own backend and PostgreSQL service |
| Image | After backend and frontend: `docker build` of the production image (not pushed), then a check that it refuses an unencrypted database |

The service containers' passwords are per-run throw-away values and the CSRF key is generated per run; no repository
secrets are needed. `backend/mvnw` is committed as executable so it runs on Linux.

## Render Blueprint (slice 11.3)

`render.yaml` describes the one web service: Docker runtime, free plan, Singapore region (choose Neon's AWS
ap-southeast-1 next to it), branch `main`, health check `/actuator/health/readiness` (database and document folder),
deploys only after the GitHub checks pass (`autoDeployTrigger: checksPass`), 30 s shutdown delay. `CSRF_SECRET` is
generated by Render; `DATABASE_URL`, `DB_USERNAME` and `DB_PASSWORD` are asked for once in the dashboard. Steps,
each done by you or with your approval:

1. Create the public GitHub repository and push `main` (needs your approval).
2. Neon: create a project in AWS ap-southeast-1 and a database; copy the host, user and password.
3. Render: New → Blueprint → select the repository; enter the three database values when asked.
4. Wait for the first deploy, then run the checks below.

## Checks on the live service (slice 11.3)

1. `GET /actuator/health/readiness` is `UP`; the landing page loads over HTTPS with the app's CSP.
2. Start a demo; the session cookie is `__Host-fp_session; Secure; HttpOnly; SameSite=Strict`.
3. Visitor address: start demos from two different networks (e.g. Wi-Fi and phone data) and check in the logs that
   the limit counts them separately; send `X-Forwarded-For: 1.2.3.4` yourself and check it is not the address used.
   Adjust `CLIENT_IP_TRUSTED_PROXIES` if Render adds more than one entry.
4. Walk the main flow (blocked invoice → receipt → re-match → submit → approve → payment-ready) by hand.
5. After a restart, an older document shows as unavailable, not as an error.
