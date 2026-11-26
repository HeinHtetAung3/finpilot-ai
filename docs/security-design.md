# FinPilot AI — Demo Security Architecture (Phase 2 design proposal)

**Status:** Approved baseline. **Implemented (Phase 3):** §2–§7 sessions, cookies, CSRF, Fetch Metadata, workspace
context, role checks, identity switching, rate limits, and the §12.1–12.3 tests. §8 cleanup job and §9 reset are
implemented (Phase 3 tasks 3.5–3.6). **Pending:** §10 uploads (Phase 6), §13 AI (Phase 9).
Tables are in [database-design.md](database-design.md); endpoints are in [api-design.md](api-design.md).

---

## 1. Threat model (what we defend against)

| Threat | Example | Primary control |
|---|---|---|
| Cross-workspace access (IDOR) | Visitor B guesses or copies an invoice UUID from visitor A | Workspace derived from the session; scoped repositories; composite FKs; 404 responses |
| Session theft | XSS reads the cookie; DB leak exposes tokens | HttpOnly cookie; only SHA-256 hashes stored; short lifetimes |
| CSRF | Malicious site makes the browser POST `/approve` | SameSite=Strict + session-bound CSRF token + Fetch Metadata check |
| Privilege escalation | Clerk calls the approve endpoint directly; client sends `role: APPROVER` | Role from the server-side session only; method security; maker-checker checks |
| Self-approval | Same identity submits and approves | Service rule + database `CHECK (decided_by <> submitted_by)` |
| Abuse and cost | Scripted creation of thousands of workspaces; AI cost spikes | Rate limits, global workspace cap, quotas, cleanup |
| Information leakage | Stack traces, other workspaces' IDs, document URLs | RFC 9457 errors without internals; 404 for foreign IDs; private storage |
| Malicious uploads | Executable renamed `.pdf`, oversized files, path traversal | Allow-list + magic bytes + size cap + random storage keys |

**Out of scope (by design):** real user accounts, passwords, SSO, real money movement.

---

## 2. Authentication model

There is **no registration and no password**. Possession of a valid **opaque session token** is the
authentication. The token is a random value with no meaning, unlike a JWT.

| Property | Decision | Reasoning (interview notes) |
|---|---|---|
| Token | 32 bytes from `SecureRandom`, Base64URL (43 chars) | 256 bits of entropy, so it can't be guessed |
| Storage | `demo_sessions.token_hash = SHA-256(token)` | A DB dump yields no usable cookies. A **fast** hash is right here: slow hashes like bcrypt protect *low-entropy* passwords, while a 256-bit random token can't be brute-forced anyway. |
| Lookup | `WHERE token_hash = sha256(cookie)` via unique index | The comparison happens on a hash the attacker can't choose, so timing side channels leak nothing useful |
| Why not JWT | Rejected | Revocation (logout, reset, role switch) would need a deny-list anyway; opaque tokens are simpler and revocable instantly |
| Why not Spring Session / HttpSession | Rejected | We need the session row to carry `workspace_id` and `active_actor_id` and to be queryable for cleanup. A small custom table is clearer and avoids new infrastructure. |

### 2.1 Cookie

| Attribute | Production | Local development |
|---|---|---|
| Name | `__Host-fp_session` (the `__Host-` prefix forces Secure, Path=/ and no Domain) | `fp_session` |
| `HttpOnly` | yes | yes |
| `Secure` | yes | no (plain `http://localhost`); configurable |
| `SameSite` | **Strict** | Strict |
| `Path` | `/` | `/` |
| `Max-Age` | Seconds until `absolute_expires_at` | same |

**Why `SameSite=Strict` works for a single-page app:** the HTML shell needs no cookie, and every API call
is a same-origin `fetch`, so the cookie is always sent where it's needed. A visitor arriving from LinkedIn
gets a page without the cookie, and the first same-site API call then includes it.

### 2.2 Deployment consequence (architecture §2 hosting)

Cookies and `SameSite` work only if the browser sees the UI and API as the **same site**.
**Proposal:** in production the frontend host reverse-proxies `/api/*` to the backend (for example a Vercel
rewrite to Render), exactly like the Vite proxy does locally. The alternative, a cross-site API with
`SameSite=None` plus CORS with credentials, is **rejected**: third-party cookie blocking in browsers makes
it unreliable, and it weakens CSRF protection. Phase 11 must confirm the chosen host supports this; it's
listed as an open item.

---

## 3. Session lifecycle

```mermaid
sequenceDiagram
    autonumber
    participant B as Browser (SPA)
    participant API as Spring Boot
    participant DB as PostgreSQL
    B->>API: POST /api/v1/demo/sessions (no cookie; Sec-Fetch-Site: same-origin)
    API->>API: Rate limit (IP), global active-workspace cap
    API->>DB: BEGIN
    API->>DB: INSERT demo_workspaces, demo_actors + roles (clerk, approver, manager)
    API->>DB: Seed synthetic data (seed_version 1)
    API->>DB: INSERT demo_sessions (token_hash, active_actor = clerk)
    API->>DB: INSERT audit_logs (SESSION_STARTED)
    API->>DB: COMMIT
    API-->>B: 201 + Set-Cookie fp_session=<token>; HttpOnly; SameSite=Strict<br/>body: {actor, actors, workspace expiry, csrfToken}
    Note over B: CSRF token kept in memory only
    B->>API: POST /api/v1/suppliers + Cookie + X-CSRF-Token
    API->>DB: Find session by sha256(cookie) (not revoked, not expired)
    API->>API: Verify CSRF token = HMAC(secret, token_hash)
    API->>API: Principal = (sessionId, workspaceId, actorId, roles)
    API->>DB: INSERT … WHERE workspace_id = principal.workspaceId
    API-->>B: 201
```

1. **Start:** `POST /demo/sessions` creates everything in **one transaction**. If seeding fails, nothing is left behind. A valid session cookie on this request gets the old session revoked (`REPLACED`).
2. **Every request:** `DemoSessionAuthenticationFilter` (a Spring Security filter) reads the cookie, hashes it and loads the session with its actor and workspace in **one query**. The session must be:
   - `revoked_at IS NULL`
   - `absolute_expires_at > now()`
   - `last_seen_at > now() − idle timeout`
   - `workspace.status = 'ACTIVE'`

   If all hold, the filter builds a `DemoPrincipal(sessionId, workspaceId, actorId, roles)` with one authority per role (`ROLE_AP_CLERK`, `ROLE_APPROVER`). If any fails, the request stays anonymous and protected endpoints return `401`.
3. **Sliding idle timeout:** `last_seen_at` is updated **at most once per minute**, so reads don't turn into a write per request.
4. **Boot / reload:** the SPA calls `GET /demo/session`. That returns the identity and a fresh copy of the CSRF token, or `401`, in which case the SPA shows "Start demo".
5. **End:** `DELETE /demo/session` revokes the session (`ENDED_BY_USER`), marks the workspace `EXPIRED` and clears the cookie.

---

## 4. CSRF protection

Three independent layers:

| Layer | Mechanism |
|---|---|
| 1. SameSite=Strict | The browser doesn't attach the cookie to cross-site requests at all |
| 2. **Session-bound CSRF token** (synchroniser pattern, HMAC variant) | `csrfToken = Base64URL(HMAC-SHA256(CSRF_SECRET, token_hash))`. It is returned in JSON bodies, never in a cookie. The SPA holds it in memory and sends `X-CSRF-Token` on every `POST/PUT/PATCH/DELETE`. The server recomputes and compares in constant time (`MessageDigest.isEqual`). |
| 3. Fetch Metadata | Reject state-changing requests whose `Sec-Fetch-Site` is `cross-site`. A missing header is allowed for older clients, since layers 1 and 2 still apply. |

**Why HMAC instead of a stored random CSRF token:**
- It needs no extra column and works across tabs and reloads, because it's re-derivable.
- It is bound to the session, unlike plain double-submit cookies, which subdomain cookie injection can defeat.
- It **rotates automatically** whenever the session token rotates (role switch, reset).

Implementation: a custom `CsrfTokenRepository` / `RequestMatcher` plugged into Spring Security's
`CsrfFilter`. Spring's built-in machinery is reused rather than reinvented.

`CSRF_SECRET` is a new environment variable (≥ 32 random bytes). `.env.example` gets a placeholder only.

**Exempt:** `POST /demo/sessions` (no session exists yet). It is still protected by Fetch Metadata, rate
limiting and SameSite. A forged "start demo" would only give the victim a fresh synthetic workspace.

---

## 5. Authorization and workspace context

### 5.1 Never trust client-supplied workspace IDs

- No request DTO, path or query parameter contains `workspaceId`.
- Jackson `FAIL_ON_UNKNOWN_PROPERTIES = true` for request bodies, so an injected `"workspaceId": "…"` returns `400`. It isn't silently ignored.
- Services get the workspace only from `CurrentActor` (a thin wrapper over the `SecurityContext` principal). Method signatures make it explicit: `supplierService.create(CurrentActor actor, CreateSupplierCommand cmd)`.

### 5.2 Scoped data access

```java
// Workspace-owned repository convention (illustrative)
interface SupplierRepository extends Repository<SupplierEntity, UUID> {
    Optional<SupplierEntity> findByWorkspaceIdAndId(UUID workspaceId, UUID id);
    Page<SupplierEntity> findByWorkspaceIdAndStatus(UUID workspaceId, SupplierStatus status, Pageable p);
    SupplierEntity save(SupplierEntity e);
}
```

- Workspace-owned repositories extend the minimal `Repository` interface, not `JpaRepository`, so **`findById` / `findAll` don't exist**.
- An **ArchUnit** test (new test-only dependency, needs approval) fails the build if a workspace-owned repository exposes unscoped finders.
- A missing **or foreign** ID → `404 Not Found`. Answering `403` would confirm that the ID exists elsewhere.
- IDs in request bodies (e.g. `supplierId` on a PO) are resolved with the same scoped lookup. A foreign ID → `422` with code `REFERENCE_NOT_FOUND`, and the composite FK is the safety net.

### 5.3 Role checks

| Where | What |
|---|---|
| Security filter chain | `/api/v1/**` requires authentication except `POST /demo/sessions` and the public health/ping endpoints |
| Method security (`@PreAuthorize`) on application services | `hasRole('AP_CLERK')` for maker actions; `hasRole('APPROVER')` for decisions |
| Domain service | Maker-checker identity rule, state-transition rules |
| Database | `CHECK (decided_by_actor_id <> submitted_by_actor_id)`, composite FKs |

The full role-to-endpoint matrix is in [api-design.md §4](api-design.md#4-authorization-matrix).

---

## 6. Safe demo role switching

**Problem:** one visitor must be able to act as the clerk, the approver *and* the finance manager (both
roles), but the system must still treat them as distinct identities.

**Design:** the visitor holds one session. The session has an `active_actor_id`, and switching changes it
**server-side only**.

```
PUT /api/v1/demo/session/actor   { "actorId": "<uuid of approver in MY workspace>" }
```

1. Look up the actor with `findByWorkspaceIdAndId(principal.workspaceId, actorId)`. A foreign actor ID → `404`.
2. In one transaction:
   - update `active_actor_id`
   - **rotate the session token** (new random token, new `token_hash`). This follows the OWASP guidance to regenerate session identifiers on privilege change and defeats session fixation.
   - write audit `ACTOR_SWITCHED` (from → to)
3. Respond with `Set-Cookie` (new token) and a body containing the new identity and **new CSRF token**. The old token and old CSRF token stop working immediately.
4. The SPA clears its query cache (each identity sees different allowed actions) and shows a persistent "Acting as: Sam Rivera — Approver" badge.

**Why it is safe:**
- The client never sends a role. It only picks an actor that the server verifies belongs to the session's workspace.
- Authority is recomputed from the database on every request, so a stale tab can't keep clerk powers after a switch.
- Every submission and decision records the **actor**, and maker-checker compares actors, not roles. The Finance Manager holds both roles, so it can submit and approve, but approving its **own** submission fails. It fails in the service (`409 SELF_APPROVAL_NOT_ALLOWED`) and, if the service were bypassed, in the database CHECK.

### 6.1 Demo identity switching is not real user authentication

| | FinPilot demo | A production AP system |
|---|---|---|
| Who authenticates | The *visitor* (possession of a random session cookie); no credentials | Each *person* (SSO / password + MFA) |
| Identities | Three fictional identities seeded into the visitor's own workspace | Real employees provisioned by an administrator |
| Switching | The same visitor may act as any identity of **their own** workspace, explicitly and audited | Impossible; a user is one identity (impersonation, if any, is a separate privileged feature) |
| What maker-checker proves | The system records *which identity* acted and refuses decider = submitter | The same rule, now separating two different *humans* |
| Reach | Only the visitor's synthetic workspace | Real company data |

**Honest limitation (good to say in interviews):** the demo models the *control*: the system tracks and
separates identities. It does not prove two different *humans* are involved, because the same visitor holds
all identities. In production, identities come from real authentication (SSO), and the same maker-checker
code, which compares actor ids and never roles, then separates real people. Identity switching cannot be used for
impersonation *across* visitors: the target identity must belong to the caller's own workspace (tested in
`WorkspaceIsolationIT`).

---

## 7. Maker-checker separation

| Check | Enforced in |
|---|---|
| Only `AP_CLERK` can submit | `@PreAuthorize` + service |
| Only `APPROVER` can approve/reject | `@PreAuthorize` + service |
| Decider ≠ submitter (identity) | Service (`409 SELF_APPROVAL_NOT_ALLOWED`) **and** DB `CHECK` |
| Decision only on `PENDING` request | Service under row lock (`409 INVALID_STATE`) |
| At most one decision per request | DB `UNIQUE (approval_request_id)` |
| Approved invoice has no open blocking exceptions | Service check at decision time |
| Approved / payment-ready invoice immutable | Service state machine; no update endpoint accepts them |

---

## 8. Expiration and cleanup

| Setting (**ASSUMPTION**, configurable) | Value |
|---|---|
| Session idle timeout | 60 minutes |
| Session absolute lifetime | 4 hours |
| Workspace `expires_at` | Equal to the session's absolute expiry (4 hours) |
| Cleanup job interval | Every 10 minutes |
| Grace period before deletion | 1 hour after expiry |
| Global cap on `ACTIVE` workspaces | 300 (new demos get `503` with a friendly "demo is busy" message) |

**Cleanup job** (`@Scheduled`, inside the monolith, no new infrastructure):

1. Take a PostgreSQL advisory lock (`pg_try_advisory_lock`). If a second instance is running, it skips.
2. `UPDATE demo_workspaces SET status = 'EXPIRED' WHERE status = 'ACTIVE' AND expires_at < now()` and revoke their sessions (`WORKSPACE_EXPIRED`).
3. In batches of 50: delete stored documents for `EXPIRED` workspaces past the grace period, then `DELETE FROM demo_workspaces WHERE id IN (…)`. The FK cascade removes all business rows, audit and sessions.
4. Delete idempotency keys older than 24 hours and AI usage records older than 90 days.
5. Log counts only (no IDs or tokens).

---

## 9. Workspace reset and audit preservation

**Chosen design: atomic replacement.** BR-11 allows "replaced atomically".

```
POST /api/v1/demo/workspace/reset   { "confirmation": "RESET" }   + X-CSRF-Token
```

In one transaction:

1. Lock the session row.
2. Create a **new** workspace with fresh actors and the seed. Its expiry is reset to the full lifetime. **ASSUMPTION:** a reset does not extend the *session's* absolute lifetime beyond 4 hours from session start, so the workspace expiry is capped at the session expiry.
3. Point the session at the new workspace and at the new actor with the **same `actor_key`** as before (clerk stays clerk).
4. Mark the old workspace `EXPIRED` with `expires_at = now()`. The cleanup job deletes it after the grace period.
5. Write audit `WORKSPACE_RESET` in the **new** workspace (entity = previous workspace id, summary with the old
   workspace's audit-event count). *As implemented:* it follows the seed's own `WORKSPACE_SEEDED` event, because the
   reset event is attributed to the visitor's new identity, which the seed creates.
6. Rotate the session token, which also rotates the CSRF token.

| Alternative | Why not |
|---|---|
| Delete and reseed the rows inside the same workspace | Concurrent requests from other tabs could interleave with a half-deleted workspace; it needs a workspace-wide lock on every request |
| Keep the workspace and add a "generation" column | Every query and constraint would need it; much more complex |

**Audit preservation rules** (resolves BRD §9 "reset retention"):

| Data | On reset | Why |
|---|---|---|
| Business audit of the old workspace | Discarded with the old workspace (after the grace period) | It describes synthetic data the visitor chose to throw away; keeping it adds no business value and grows storage |
| Reset event | Kept as the **first event** of the new workspace's audit trail | The visitor can see that a reset happened |
| Operational record | Structured application log line `workspace.reset` (no IDs exposed to other users, no IP) | Lets operators see reset volume or abuse |
| AI usage records | Kept (`workspace_id` set to NULL on deletion) | Global cost caps must survive resets |
| Sessions | The **same** session moves to the new workspace (token rotated); no other session is touched | The visitor keeps working without re-entering the demo |
| Uploaded documents | Stay in private storage with the old workspace until cleanup deletes the files, then the rows | Never reachable from the new workspace; no orphaned files |
| AI extraction results and other generated data | Deleted with the old workspace | Derived from data the visitor discarded |
| Seeded records | Re-created fresh (current `seed_version`) in the new workspace | Same starting point every time |

Rate limit: 10 resets per hour per session.

---

## 10. File upload rules

Upload is built with invoices (Phase 6), but the rules are fixed now. Storage goes through a `DocumentStorage`
interface: a local-disk implementation for development and an S3-compatible private-bucket implementation for
deployment (Phase 11), so no business code depends on where files live.

- Allow-list `application/pdf`, `image/png`, `image/jpeg`. The type is verified by **magic bytes**, not by the extension or the client's `Content-Type`.
- Size ≤ 5 MB (`spring.servlet.multipart.max-file-size`), at most 3 files per invoice.
- Stored under a random `storage_key` (UUID), never under the user's filename, so path traversal is impossible. Local dev uses a directory outside the web root; production uses a private bucket.
- Downloads go through an authenticated, workspace-scoped endpoint with `Content-Disposition: attachment` and `X-Content-Type-Options: nosniff`. There are no public URLs.
- Previews (BD-17) use the same scoped endpoint with `Content-Disposition: inline`, `Content-Security-Policy: sandbox`
  (no scripts, no same-origin access) and `nosniff`, for the three allowed types only.
- Document contents are never logged and never written to audit (the audit records the sanitised name, type and size).
- **Implemented (Phase 6):** `LocalDiskDocumentStorage` under `finpilot.documents.local-root` (default
  `backend/var/documents`, git-ignored; a temp directory in tests). Keys are `<workspaceId>/<uuid>` and validated
  against that shape, so traversal is impossible. A file written in a transaction that rolls back is removed again;
  files of deleted rows are removed after the commit; workspace cleanup publishes `WorkspacesDeletedEvent` and the
  workspace's folder is removed after its commit. Every API response keeps `X-Frame-Options: DENY` except
  `/preview` (`SAMEORIGIN`, plus `frame-ancestors 'self'`), so the app can show previews in an iframe.

---

## 11. Abuse controls and hardening

| Control | Proposal |
|---|---|
| Rate limiting | In-memory token buckets (no Redis): demo creation 10/hour per client IP; mutating requests 120/min per session; reset 10/hour per session. Responds `429` with `Retry-After`. **Limitation:** per-instance, which is fine for the single-instance demo; documented for scale-out. |
| Client IP | Taken from `X-Forwarded-For` **only** behind a configured trusted proxy (`server.forward-headers-strategy`); otherwise the socket address |
| Request size | JSON body ≤ 256 KB; list `size` ≤ 100 |
| Security headers | Spring defaults (nosniff, frame DENY, no-cache on API). HSTS in production. A strict CSP (`default-src 'self'`) is set by the frontend host. |
| Logging | Never log cookies, tokens, CSRF values, request bodies of uploads, or document text. MDC `requestId` on every log line. |
| Errors | RFC 9457 problem JSON (Phase 1 handler) plus a stable `code` field |
| Secrets | `CSRF_SECRET` and DB credentials from the environment only |

---

## 12. Security test plan

All of these are integration tests against the real `finpilot_test` PostgreSQL. A shared fixture creates
**two** demo sessions: **A** and **B**, each with its own seeded workspace.

### 12.1 Cross-workspace isolation (BRD scenario 5)

| # | Test | Expected |
|---|---|---|
| I-1 | For **every** `GET /…/{id}` endpoint: session B requests A's resource ID | `404`, generic body, no data from A |
| I-2 | For every mutating `/{id}` endpoint: B attempts update/transition on A's ID | `404`, and A's row (version, status) unchanged |
| I-3 | B creates a PO referencing A's `supplierId` (body reference) | `422 REFERENCE_NOT_FOUND`; nothing inserted |
| I-4 | List endpoints for B never contain any of A's IDs | Pass |
| I-5 | B switches actor to A's actor ID | `404`; B's session unchanged |
| I-6 | Body contains `"workspaceId": "<A>"` | `400` (unknown property) |
| I-7 | Direct SQL insert linking rows of two workspaces | Composite FK violation (DB-level proof) |
| I-8 | B resets its workspace | A's data and session unaffected |
| I-9 | Audit query for B returns no A events | Pass |

The isolation suite is **table-driven**: each feature registers its endpoints in an
`IsolationEndpointCatalog`, and a test fails if a controller mapping exists that is not in the catalog. That
way, new endpoints can't skip isolation testing.

*Implemented in slice 3.* Each attack is checked for (1) the expected status, (2) no victim identifiers in the
response, (3) an unchanged digest of all victim rows in every workspace-owned table (tables discovered from
PostgreSQL's catalog, so new tables are covered automatically) and (4) a still-working victim session.
`SchemaIsolationIT` checks every workspace-owned table for a cascading FK to `demo_workspaces`, composite
(`workspace_id`-including) FKs to other workspace-owned tables, and an index leading with `workspace_id`.

### 12.2 Session and CSRF

| # | Test | Expected |
|---|---|---|
| S-1 | No cookie / random cookie / revoked / idle-expired / absolute-expired session | `401` |
| S-2 | Session whose workspace is `EXPIRED` | `401` |
| S-3 | Mutating request without `X-CSRF-Token`, or with session A's token on session B | `403` |
| S-4 | `Sec-Fetch-Site: cross-site` on a mutating request | `403` |
| S-5 | Response cookie attributes (HttpOnly, SameSite=Strict, Secure in prod profile, Path=/) | Asserted |
| S-6 | DB contains only the 32-byte hash, never the token | Asserted |
| S-7 | After actor switch: old cookie → `401`, old CSRF → `403` | Pass |
| S-8 | Demo-creation rate limit and global cap | `429` / `503` |

### 12.3 Authorization and maker-checker (BRD scenario 6)

| # | Test | Expected |
|---|---|---|
| A-1 | Clerk calls approve / reject | `403` |
| A-2 | Approver calls create supplier / submit | `403` |
| A-3 | Finance Manager (both roles) submits, then approves own submission | `409 SELF_APPROVAL_NOT_ALLOWED`; Sam Rivera can approve the same request |
| A-3b | Clerk submits, switches to Approver identity, approves | `200`: different identities, which is allowed and audited as two actors |
| A-4 | Second decision on an already decided request | `409` |
| A-5 | Two concurrent approve calls | Exactly one `200`, one `409` |
| A-6 | Direct SQL insert with decided_by = submitted_by | CHECK violation |

### 12.4 Reset and cleanup

Reset is atomic: failure injected mid-seed → old workspace still active. After reset the old IDs return
`404`. The cleanup job deletes only expired workspaces past the grace period, and AI usage rows survive
with a NULL workspace.

---

**Phase 10 review:** see [security-review.md](security-review.md). Added from it: a 256 kB limit on request bodies
that are not uploads, and defensive headers on every API response (CSP `default-src 'none'`, `no-referrer`,
permissions policy, same-origin COOP/CORP).

## 13. AI security boundaries (designed now, built in Phase 9)

| Risk | Control |
|---|---|
| Credential exposure | Provider API key only in server environment variables; never sent to the browser or logged |
| Cross-workspace leakage into prompts | The assistant's context is assembled **only** from workspace-scoped, read-only application queries using the server-resolved workspace, the same scoped repositories as the API |
| Prompt injection from documents | Document text is untrusted data: delimited, length-limited and never allowed to change instructions or call tools; outputs are validated against a strict JSON schema; nothing the model returns is executed |
| AI deciding finance outcomes | AI can extract fields (a human must confirm) and explain existing discrepancies; it can never create approvals, change matching results or bypass validation |
| Cost abuse (implemented) | Document measured before the paid call and answer capped, so the reserved worst case is real; no automatic retries; per-workspace quotas and a global daily budget from `ai_usage_records`; input-size limits; provider timeouts; demo fallback when the budget is used up |
| AI inventing facts in explanations (implemented) | The model gets only the finished deterministic explanation, never records or tools. Its wording is shown only if every number in each item comes from that item's facts, with no number words, markup, links, control characters or advice to approve, waive, pay or delete; otherwise the fixed wording is shown. The check sees numbers, not meaning, so AI text is labelled and the stored values stay beside it |
| Assistant leaking or inventing data (implemented) | The model, if switched on, sees only the question and returns one of eight fixed question types plus a reference, which is validated and resolved only in the caller's workspace. Answers and figures are produced by code from the same workspace-scoped read services as the API. Requests to act or to recommend decisions are declined. Questions are not stored; the audit keeps their length |
| Sensitive logging | Prompts, document text and model output are not logged; only token counts, latency and outcome |
| Provider failure | Timeouts, no blind retries of non-idempotent calls, a clear "AI unavailable" state; manual entry always works |
