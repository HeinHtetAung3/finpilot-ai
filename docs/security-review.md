# Security review (Phase 10, slice 2)

**Date:** 2026-11-26 · **Scope:** backend API, its configuration and dependencies, the frontend's dependencies, the Git
history. **Method:** reading the security code and configuration against `security-design.md`, then probing a running
backend (a separate instance on `finpilot_test`, never `finpilot_dev`) with crafted requests, then scanning. Every
finding below was reproduced before it was fixed and has a test that fails without the fix.

Not used (not approved for installation): OWASP dependency-check (backend libraries against vulnerability databases),
JaCoCo, axe. So the backend dependency check is limited to "are we on current releases".

## What was checked and held

| Area | Result |
|---|---|
| Sessions | Opaque random token, stored as SHA-256; cookie `HttpOnly`, `SameSite=Strict`, `Path=/`, `Max-Age` = absolute lifetime; `Secure` and the `__Host-` prefix are configuration for HTTPS (Phase 11). A forged cookie gets `401`. |
| CSRF | Session-bound HMAC token on every state-changing request (`403 CSRF_INVALID` without it); `Sec-Fetch-Site: cross-site` and `same-site` refused (`403`). |
| CORS | No CORS configuration: a foreign origin gets no `Access-Control-Allow-Origin`, preflights are refused. |
| Authorization | Deny by default; role checks on services; cross-workspace access covered by the isolation catalogue (every endpoint, incl. the new dashboard). |
| Input | Unknown JSON properties refused (no smuggled `workspaceId`); deeply nested JSON refused; page size 1–100; sort fields allow-listed; uploads ≤ 5 MB with type sniffing. |
| Error exposure | No stack traces, exception names or server versions (also on Tomcat's own error page). |
| Actuator | Only `health` (no details) and its probes; `/actuator/env`, `/heapdump` etc. are not reachable. |
| AI boundaries | Covered in slices 9.1–9.5: key only on the server, never logged; quotas and a daily budget; provider output validated; the assistant's model never sees workspace data. |
| Secrets | `.env` is ignored and was never committed; the whole Git history contains only placeholders (`configure_later`, `replace_me`, test keys). |

## Findings

| # | Severity | Finding | Fix | Test |
|---|---|---|---|---|
| S-1 | Medium | **Request bodies had no size limit.** A 50 MB JSON body was read and parsed in full (1.7 s); a few in parallel could exhaust memory. Uploads were limited, plain JSON was not. | `RequestSizeLimitFilter` before security: a declared `Content-Length` above 256 kB → `413 REQUEST_TOO_LARGE` at once; a body without a length (chunked) is counted while read and stops at the limit. The largest real body (an invoice with 50 lines) is about 30 kB. Uploads keep their own limits. | `SecurityHardeningIT` (both cases fail with the filter disabled) |
| S-2 | Low | **Missing defensive response headers:** no `Content-Security-Policy`, `Referrer-Policy`, `Permissions-Policy`, `Cross-Origin-Opener-Policy`, `Cross-Origin-Resource-Policy`. | API responses: `default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'`, `no-referrer`, a restrictive permissions policy, `same-origin` COOP/CORP. Document previews keep their own `sandbox` policy. | `SecurityHardeningIT` |
| S-3 | Low | **Two error messages described internals or echoed input:** `No static resource api/v1/nope.` and `Failed to convert 'id' with value: '…'`. | `Not found.` and `Invalid value for 'id'.` | `SecurityHardeningIT` |

## Remaining risks and recommendations

| Item | Why it stays | Recommendation |
|---|---|---|
| Spring Boot 4.1.2 (4.1.3 and 4.2.0 exist) | Both released 2026-11-19, less than two weeks ago (pinning rule) | Upgrade to the 4.1.x patch after 2026-12-03, with your approval |
| `npm audit`: 7 moderate findings, all `minimatch` inside the lint tooling (`typescript-eslint`) | Development only, never shipped; the fix changes dependency versions | `npm audit fix`, with your approval; runtime dependencies: 0 findings |
| Backend libraries not checked against vulnerability databases | OWASP dependency-check not approved | Approve it, or rely on GitHub Dependabot once the repository is pushed (Phase 11) |
| The SPA's own HTML has no CSP yet | It is served by Vite in development; production hosting is Phase 11 | Phase 11: CSP for the static site (`default-src 'self'`), HSTS, `Secure` + `__Host-` cookie |
| Rate limits are in memory (per instance) | Accepted earlier (known issue #4) | Revisit if the deployment runs several instances |
| A database constraint violation logs PostgreSQL's message, which can include the conflicting value | Values are synthetic; the response never contains it | Accept for the demo |
