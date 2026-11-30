# FinPilot AI — REST API Design (Phase 2 design proposal)

**Status:** Proposed contract. Endpoints are implemented slice by slice
([phase-2-implementation-plan.md](phase-2-implementation-plan.md)). Business rules are in
[business-workflows.md](business-workflows.md), and security in [security-design.md](security-design.md).

---

## 1. Principles

- Base path **`/api/v1`**. JSON only (`application/json`), except document upload (`multipart/form-data`).
- Resource-oriented URLs. **State transitions are explicit action sub-resources** (`POST /invoices/{id}/submit`) rather than `PATCH status`. Each action has its own authorization, validation and audit event.
- **DTOs only.** JPA entities never leave the service layer. Request and response records live in each module's `api` package.
- **No workspace IDs anywhere in the contract.** The workspace comes from the session cookie.
- Unknown JSON properties → `400` (`FAIL_ON_UNKNOWN_PROPERTIES`).
- Responses never expose internal session IDs, storage keys or other workspaces' data.

## 2. Conventions

### 2.1 Data formats

| Kind | JSON format | Example |
|---|---|---|
| IDs | UUID string | `"0193f0c2-…"` |
| Money amounts | **String**, 2 decimals | `"1250.00"` |
| Unit prices | String, up to 4 decimals | `"100.0000"` |
| Quantities | String, up to 3 decimals | `"10.000"` |
| Currency | ISO 4217 code | `"EUR"` |
| Business dates | ISO date | `"2026-03-01"` |
| Instants | ISO-8601 UTC | `"2026-03-01T09:30:00Z"` |
| Enums | UPPER_SNAKE string | `"PENDING_APPROVAL"` |

*Why strings for money:* JavaScript numbers are binary floating point, so `0.1 + 0.2 ≠ 0.3`. The server
parses decimal strings straight into `BigDecimal` and rejects more decimal places than allowed.

### 2.2 Headers

| Header | Direction | Purpose |
|---|---|---|
| `Cookie: fp_session` | request | Authentication (HttpOnly; set by the server) |
| `X-CSRF-Token` | request | Required on POST/PUT/PATCH/DELETE (except `POST /demo/sessions`) |
| `Idempotency-Key` | request | Required on `POST /purchase-orders/{id}/receipts`; optional on other creates |
| `X-Request-Id` | response | Correlation ID, also included in error bodies as `requestId` |

### 2.3 Pagination, sorting and filtering

`GET` list endpoints accept `page` (0-based, default 0), `size` (default 20, max 100) and
`sort=field,asc|desc`. Sort fields come from a per-endpoint allow-list; an unknown field → `400`.

```json
{
  "items": [ { "...": "..." } ],
  "page": { "number": 0, "size": 20, "totalElements": 57, "totalPages": 3 }
}
```

A stable custom envelope (`PageResponse<T>`) is used instead of serialising Spring's `Page`, whose JSON shape
isn't a stable contract. Offset pagination is enough for demo-scale data; cursor pagination is the noted
upgrade path.

### 2.4 Optimistic concurrency

Mutable aggregates return a `version`. Update requests must send it back. A mismatch → `409` with code
`VERSION_CONFLICT`, and the UI offers to reload.

### 2.5 Errors (RFC 9457 problem details)

```json
{
  "type": "about:blank",
  "title": "Unprocessable business request",
  "status": 422,
  "detail": "Received quantity would exceed the ordered quantity on line 2.",
  "code": "OVER_RECEIPT",
  "requestId": "6f1c…",
  "errors": [ { "field": "lines[1].quantity", "message": "Exceeds remaining quantity 4.000" } ]
}
```

| Status | When | Example `code` |
|---|---|---|
| 400 | Malformed JSON, field validation, unknown property, bad sort | `VALIDATION_FAILED` |
| 401 | No or invalid or expired session | `SESSION_REQUIRED` |
| 403 | Authenticated but wrong role; CSRF failure | `FORBIDDEN_ROLE`, `CSRF_INVALID` |
| 404 | Not found **or in another workspace** (indistinguishable) | `NOT_FOUND` |
| 409 | Invalid state transition, version conflict, duplicate key, self-approval | `INVALID_STATE`, `VERSION_CONFLICT`, `DUPLICATE_SUPPLIER_CODE`, `SELF_APPROVAL_NOT_ALLOWED` |
| 413 | Upload too large | `FILE_TOO_LARGE` |
| 415 | Unsupported media type | `UNSUPPORTED_MEDIA_TYPE` |
| 422 | Valid request that breaks a business rule | `OVER_RECEIPT`, `REFERENCE_NOT_FOUND`, `SUPPLIER_INACTIVE`, `MATCHING_FAILED` |
| 429 | Rate limit | `RATE_LIMITED` (+ `Retry-After`) |
| 503 | Demo capacity reached | `DEMO_CAPACITY_REACHED` |
| 500 | Unexpected | `INTERNAL_ERROR` (generic text only) |

The boundary between `400` and `422`: `400` covers errors that can be checked from the request alone
(format, required fields, ranges). `422` covers errors that need database state (references, quantities,
supplier status).

### 2.6 Idempotency

When a client sends `Idempotency-Key` (a UUID), the server stores the key with a request hash and the
response for 24 hours:
- same key + same request → the stored response is replayed
- same key + different request → `409 IDEMPOTENCY_KEY_REUSED`

It is required for goods receipts, because a double-submitted receipt would double the received quantity.
State transitions (`submit`, `approve`) are naturally idempotent-safe: a repeated call gets `409 INVALID_STATE`.

---

## 3. Endpoints

Legend: **Role** = `C` requires AP_CLERK, `A` requires APPROVER, `Any` = any signed-in identity,
`Public` = no session. An actor may hold both roles (Finance Manager).
Audit actions written by each endpoint are listed in §5.

### 3.1 Demo session and workspace

| Method | Path | Role | Purpose |
|---|---|---|---|
| POST | `/demo/sessions` | Public | Start a demo: workspace + actors + seed + session. **201** + `Set-Cookie` |
| GET | `/demo/session` | Any | Current identity, actors, expiry, CSRF token. **401** if none |
| DELETE | `/demo/session` | Any | End the demo (revoke, expire workspace, clear cookie). **204** |
| PUT | `/demo/session/actor` | Any | Switch identity. **200** + rotated cookie |
| POST | `/demo/workspace/reset` | Any | Atomic reset. **200** + rotated cookie |

`SessionResponse` (returned by all of the above except DELETE):

```json
{
  "actor": { "id": "…", "displayName": "Jordan Lee", "title": "AP Clerk", "roles": ["AP_CLERK"] },
  "availableActors": [
    { "id": "…", "displayName": "Jordan Lee", "title": "AP Clerk", "roles": ["AP_CLERK"] },
    { "id": "…", "displayName": "Sam Rivera", "title": "Approver", "roles": ["APPROVER"] },
    { "id": "…", "displayName": "Morgan Diaz", "title": "Finance Manager", "roles": ["AP_CLERK", "APPROVER"] }
  ],
  "workspace": { "seedVersion": 1, "createdAt": "…", "expiresAt": "…" },
  "sessionExpiresAt": "…",
  "csrfToken": "q0Zr…"
}
```

The workspace UUID is deliberately not included. The client has no use for it.

| Request | Validation |
|---|---|
| `PUT /demo/session/actor` `{ "actorId": "uuid" }` | Required; must be an actor of the session's workspace, otherwise `404` |
| `POST /demo/workspace/reset` `{ "confirmation": "RESET" }` | Must equal `"RESET"` exactly, otherwise `400` |

### 3.2 Dashboard (BR-12)

| Method | Path | Role | Purpose |
|---|---|---|---|
| GET | `/dashboard/summary` | Any | Counts and totals computed live from workspace records |

```json
{
  "invoices": { "draft": 2, "pendingApproval": 1, "approved": 0, "rejected": 1, "paymentReady": 1 },
  "openExceptions": 2,
  "purchaseOrders": { "draft": 1, "open": 2, "received": 1 },
  "totalsByCurrency": [ { "currency": "EUR", "pendingApprovalAmount": "1250.00", "paymentReadyAmount": "980.00" } ],
  "recentActivity": [ { "occurredAt": "…", "summary": "Sam Rivera approved AP-000001", "entityType": "INVOICE", "entityId": "…" } ]
}
```

Totals are grouped **by currency**, because amounts in different currencies are never added together.

Implemented (Phase 10): exactly this shape. `purchaseOrders.open` counts `ISSUED` and `PARTIALLY_RECEIVED`;
`recentActivity` holds the 8 newest audit events (each also with `action`, `actorDisplayName` and `entityLabel`;
`entityId` is null for session and workspace events, as in the audit API). Computed on every request with aggregate
SQL scoped to the caller's workspace; nothing is cached or stored.

**Period (UI slice U3, ui-design §12.6 D3).** Optional query parameters `from` and `to` (ISO dates, inclusive) choose
the period of the invoice-date figures. Without them the period is the last 8 Monday-to-Sunday weeks up to today
(UTC). `from` after `to`, or a period longer than 366 days, is `400 INVALID_PERIOD`; a value that is not a date is
`400 BAD_REQUEST`. Only two fields follow the period; every status count and the approval/payment totals stay "as of
now":

```json
"period": { "from": "2026-10-05", "to": "2026-11-28", "invoiceCount": 7,
            "totalsByCurrency": [ { "currency": "EUR", "amount": "2142.00" } ] },
"invoiceVolume": [ { "weekStart": "2026-10-05", "invoices": 0 }, "…one entry per week of the period…" ]
```

`period` counts the invoices dated in the period whatever their status, with their totals per currency.
`invoiceVolume` has one entry per week touched by the period; the first and last week count only the days inside it.

### 3.3 Suppliers (BR-03) — first complete feature

| Method | Path | Role | Purpose |
|---|---|---|---|
| GET | `/suppliers?status=&currency=&q=&page=&size=&sort=` | Any | List; `q` searches code/name; `currency` (`USD`, `EUR`, `GBP`, exact) filters by default currency, anything else is `400 INVALID_FILTER` (UI slice U4); sort `name`, `supplierCode`, `createdAt` |
| POST | `/suppliers` | C | Create (status `ACTIVE`). **201** + `Location` |
| GET | `/suppliers/{id}` | Any | Detail |
| PUT | `/suppliers/{id}` | C | Update editable fields (requires `version`) |
| POST | `/suppliers/{id}/deactivate` | C | `ACTIVE → INACTIVE` |
| POST | `/suppliers/{id}/reactivate` | C | `INACTIVE → ACTIVE` |

There is no `DELETE`: suppliers are deactivated, not deleted (WF-02).

`CreateSupplierRequest` / `UpdateSupplierRequest`:

| Field | Rules |
|---|---|
| `supplierCode` | Create only (immutable afterwards). Required, `^[A-Z0-9-]{3,20}$`, unique in workspace → `409 DUPLICATE_SUPPLIER_CODE` |
| `name` | Required, trimmed, 2–200 chars |
| `contactName` | Optional, ≤ 120 |
| `contactEmail` | Optional, valid e-mail, domain `example.com`, `example.org` or `*.test` |
| `defaultCurrency` | Required, one of `USD`, `EUR`, `GBP` |
| `paymentTermsDays` | Required integer 0–180 |
| `version` | Update only, required |

`SupplierResponse`: `id, supplierCode, name, contactName, contactEmail, defaultCurrency, paymentTermsDays,
status, version, createdAt, updatedAt`. Deactivate/reactivate on the wrong status → `409 INVALID_STATE`.

### 3.4 Purchase orders (BR-04)

| Method | Path | Role | Purpose |
|---|---|---|---|
| GET | `/purchase-orders?status=&supplierId=&q=&page=&size=&sort=` | Any | List with derived total |
| POST | `/purchase-orders` | C | Create `DRAFT` with lines |
| GET | `/purchase-orders/{id}` | Any | Detail with lines (received progress: `GET /purchase-orders/{id}/receipts`; invoiced quantities arrive with invoices) |
| PUT | `/purchase-orders/{id}` | C | Replace header + lines (`DRAFT` only, `version`) |
| DELETE | `/purchase-orders/{id}` | C | Discard draft (`DRAFT` only). **204** |
| POST | `/purchase-orders/{id}/issue` | C | `DRAFT → ISSUED` |
| POST | `/purchase-orders/{id}/cancel` | C | `ISSUED` without receipts → `CANCELLED`; body `{ "reason": "…" }` (10–500 chars) |
| POST | `/purchase-orders/{id}/close` | C | Short close (D-D2): `PARTIALLY_RECEIVED → CLOSED`; body `{ "reason": "…" }` (10–500 chars) |

`CreatePurchaseOrderRequest`: `supplierId` (scoped lookup; must be `ACTIVE` → otherwise `422`), `currency`
(allowed set), `orderDate`, `expectedDeliveryDate?` (≥ orderDate), `notes?` (≤ 1000), and `lines[1..50]`.
Each line has `itemCode?`, `description` (1–300), `quantity` (> 0, ≤ 3 dp), `unitOfMeasure` (1–10) and
`unitPrice` (≥ 0, ≤ 4 dp). Line numbers and amounts are assigned by the server.
Adding, editing and removing draft lines is done by `PUT` with the complete line list (the draft is replaced as a
whole, validated as a whole, and protected by `version`); issued POs reject `PUT` with `409 INVALID_STATE`.

### 3.5 Goods receipts (BR-05)

| Method | Path | Role | Purpose |
|---|---|---|---|
| POST | `/purchase-orders/{id}/receipts` | C | Post a receipt. **Idempotency-Key required** |
| GET | `/purchase-orders/{id}/receipts` | Any | Receiving overview: per-line `quantityOrdered` / `quantityReceived` / `quantityRemaining` plus the PO's receipts |
| GET | `/goods-receipts?purchaseOrderId=&from=&to=&page=&size=` | Any | All receipts |
| GET | `/goods-receipts/{id}` | Any | Detail |

`PostGoodsReceiptRequest`: `receivedDate` (≥ PO order date and not in the future, with one day of tolerance for
visitors ahead of UTC → otherwise `422 INVALID_RECEIVED_DATE`), `notes?` (≤ 1000), and `lines[1..50]`, each
`{ purchaseOrderItemId, quantity }` (> 0, ≤ 3 dp, ≤ 1,000,000) with no duplicate line IDs (`400`).
- A line of another order (or another workspace) → `422 REFERENCE_NOT_FOUND` with `errors[].field`
  `lines[i].purchaseOrderItemId`.
- Over-receipt → `422 OVER_RECEIPT`; `errors[]` names each offending `lines[i].quantity` with the already
  received and the remaining quantity. **Nothing** is posted (whole-receipt rejection, WF-21).
- PO not `ISSUED` / `PARTIALLY_RECEIVED` → `409 INVALID_STATE`.
- Missing `Idempotency-Key` → `400 IDEMPOTENCY_KEY_REQUIRED`. A retry with the same key and body returns the
  stored `201` (header `Idempotent-Replayed: true`); a failed post stores nothing, so a corrected retry may reuse
  the key.
- The PO row is locked (`SELECT … FOR UPDATE`) while received quantities are summed, so concurrent receipts
  cannot together exceed the ordered quantity. Receipts are immutable (no PUT/DELETE; a database trigger rejects
  updates).

### 3.6 Invoices (BR-06)

| Method | Path | Role | Purpose |
|---|---|---|---|
| GET | `/invoices?status=&matchStatus=&supplierId=&q=&page=&size=&sort=` | Any | List |
| POST | `/invoices` | C | Create `DRAFT` |
| GET | `/invoices/{id}` | Any | Detail: lines, documents, possible duplicates. Matching results, exceptions and approval history have their own endpoints (filter by invoice) |
| PUT | `/invoices/{id}` | C | Replace header + lines (`DRAFT` only, `version`) |
| DELETE | `/invoices/{id}` | C | Discard draft. **204**; revision > 1 (has approval history) → `409 INVALID_STATE` |
| GET | `/invoices/{id}/history` | Any | Audit history of the invoice, oldest first (actor snapshot, action, allow-listed changes) |
| POST | `/invoices/{id}/documents` | C | Upload (multipart `file`). **201** |
| GET | `/invoices/{id}/documents/{documentId}/content` | Any | Download (attachment, nosniff) |
| GET | `/invoices/{id}/documents/{documentId}/preview` | Any | Inline preview, PDF/PNG/JPEG only, `CSP: sandbox` (BD-17) |
| DELETE | `/invoices/{id}/documents/{documentId}` | C | Remove a document from a draft. **204** |
| POST | `/invoices/{id}/revise` | C | `REJECTED → DRAFT` (revision + 1) |
| POST | `/invoices/{id}/payment-ready` | C | `APPROVED → PAYMENT_READY` |

`CreateInvoiceRequest`:

| Field | Rules |
|---|---|
| `supplierId` | Required, scoped, `ACTIVE` |
| `purchaseOrderId` | Optional (missing → `PO_NOT_FOUND` at matching), scoped |
| `invoiceNumber` | Required, 1–50 chars |
| `invoiceDate` / `dueDate?` | `dueDate ≥ invoiceDate` |
| `currency` | Allowed set |
| `subtotalAmount`, `taxAmount`, `totalAmount` | Required, ≥ 0, ≤ 2 dp, as printed on the invoice |
| `lines[1..50]` | `purchaseOrderItemId?` (scoped), `description` 1–300, `quantity > 0`, `unitPrice ≥ 0` |
| `notes?` | ≤ 1000 |

**Documents** (multipart part `file`, drafts only): type decided by magic bytes (`415 UNSUPPORTED_FILE_TYPE`
otherwise, whatever the name or claimed type), empty → `400 EMPTY_FILE`, > 5 MB → `413 FILE_TOO_LARGE`, a fourth
document → `409 DOCUMENT_LIMIT_REACHED`, the same bytes twice → `409 DUPLICATE_DOCUMENT`, non-draft → `409
INVALID_STATE`. The filename is sanitised display text; the file is stored under a random key. The invoice detail
lists `documents[]` (id, filename, mediaType, sizeBytes, uploadedAt).

Saving a draft checks **shape** (above) and that every referenced id exists in the caller's workspace (`422
REFERENCE_NOT_FOUND` with `errors[].field`) and the supplier is active (`422 SUPPLIER_INACTIVE`). It does **not**
require supplier, PO, currency, PO lines and stated totals to agree: drafts hold what the supplier sent, and
matching reports each inconsistency (Phase 7, rules M1–M10). Responses add the server's `linesTotal` (Σ line
amounts) next to the stated `subtotalAmount`, and `possibleDuplicates` (other non-rejected invoices of the same
supplier with the same normalised number, BD-13).

### 3.7 Matching (BR-07)

| Method | Path | Role | Purpose |
|---|---|---|---|
| POST | `/invoices/{id}/match` | C | Run matching on a `DRAFT` (does not change workflow status) |
| GET | `/invoices/{id}/matching-results?page=&size=` | Any | History of runs |
| GET | `/matching-results/{id}` | Any | One run with discrepancies and input snapshot |

`MatchingResultResponse`:

```json
{
  "id": "…", "runNumber": 3, "rulesVersion": 1, "outcome": "EXCEPTION", "trigger": "MANUAL",
  "checkedAt": "…", "checkedBy": { "displayName": "Jordan Lee", "title": "AP Clerk" },
  "discrepancies": [
    { "code": "QUANTITY_EXCEEDS_RECEIPTS", "severity": "BLOCKING", "invoiceLine": 1, "poLine": 1,
      "expected": "6.000", "actual": "10.000",
      "message": "Invoiced 10.000 but only 6.000 received and not yet billed." }
  ],
  "exceptionsOpened": 1, "exceptionsResolved": 0
}
```

Implemented (Phase 7 slice 1): `POST /invoices/{id}/match` returns `200` with the run (drafts only, otherwise `409
INVALID_STATE`; AP_CLERK). Response fields: `id, invoiceId, invoiceReference, runNumber, rulesVersion,
priceTolerancePercent, invoiceRevision, invoiceVersion, trigger, outcome, checkedAt, checkedBy, lines[]
(invoiceLine, poLine, invoicedQuantity, invoiceUnitPrice, orderedQuantity, poUnitPrice, receivedQuantity,
previouslyBilledQuantity, availableQuantity, outcome), discrepancies[] (code, severity, invoiceLine, poLine, expected,
actual, tolerancePercent, message)` in rule order. `exceptionsOpened/exceptionsResolved` arrive with exceptions
(slice 2). Line rules M5–M8 run only when a billable PO exists (`ISSUED`, `PARTIALLY_RECEIVED`, `RECEIVED` or
short-`CLOSED`); M6 takes precedence over M7; lines billing the same PO line are summed for M7; M9 is one finding.
A run locks PO → invoice; a PO change between reading and locking gives `409 CONCURRENT_CHANGE` (retry).

### 3.8 Exceptions (BR-08)

| Method | Path | Role | Purpose |
|---|---|---|---|
| GET | `/exceptions?status=&code=&invoiceId=&page=&size=&sort=` | Any | Work queue (default `status=OPEN`) |
| GET | `/exceptions/{id}` | Any | Detail with notes and the related discrepancy |
| POST | `/exceptions/{id}/notes` | C | Add investigation note `{ "note": "3–1000 chars" }` |

There is no "resolve" endpoint: exceptions clear by fixing data and re-running matching (WF-41).

Implemented (Phase 7 slice 2): `status` = `OPEN` (default), `RESOLVED` or `ALL`; `code` from the ten discrepancy codes;
`sort` by `openedAt` (default, newest first) or `code`; unknown values → `400 INVALID_FILTER`. Items carry `invoice
{id, reference, status}`, `invoiceLine`, `poLine`, `expected`, `actual`, `message` (latest finding), `openedAt`,
`resolvedAt`, `noteCount`. Detail adds `openedByRun`, `lastSeenRun`, `resolvedByRun`, `resolutionType`
(`DATA_CORRECTED`), `previousExceptionId` (the same issue resolved earlier) and the `events[]` timeline (`OPENED` /
`RESOLVED` by "Matching" with the run number, `NOTE_ADDED` with actor and note). Notes are AP_CLERK, 3–1000 characters,
on open or resolved exceptions; the audit records the action and length, not the free text. A run's response reports
`exceptionsOpened` / `exceptionsResolved`.

### 3.9 Submission and approvals (BR-09)

| Method | Path | Role | Purpose |
|---|---|---|---|
| POST | `/invoices/{id}/submit` | C | `{ "assignedApproverId"? }`. Re-run matching in the same transaction; if `MATCHED` → create `PENDING` request (**201**). If not → `422 MATCHING_FAILED` with the result |
| GET | `/approval-requests?status=&invoiceId=&page=&size=&sort=` | Any | Queue (default `PENDING`, `ALL` for every status, oldest first); `invoiceId` gives one invoice's approval history |
| GET | `/approval-requests/{id}` | Any | Request, invoice summary, evidence (matching result), decision |
| POST | `/approval-requests/{id}/approve` | A | `{ "comment"?: "≤ 500" }` |
| POST | `/approval-requests/{id}/reject` | A | `{ "reason": "10–500 chars" }` |

Errors: `409 SELF_APPROVAL_NOT_ALLOWED`, `409 INVALID_STATE` (already decided), `422 OPEN_EXCEPTIONS`,
`403 NOT_ASSIGNED_APPROVER`, `422 INVALID_APPROVER`, `409 DUPLICATE_INVOICE` (database backstop behind rule M10).

Implemented (Phase 8 slice 1): a blocked submission **commits** its SUBMIT run and exceptions, stays `DRAFT` and
returns the run as `matchingResult` in the 422 problem. The assigned approver must be another identity of the
workspace with the APPROVER role; it is checked before matching runs. Decisions check, in this order: still pending,
decider ≠ submitter, assigned approver. Summaries carry `canDecide` / `blockedReason` (`DECIDED`, `NOT_APPROVER`,
`OWN_SUBMISSION`, `ASSIGNED_TO_OTHER`) as display hints only. The detail adds `evidence`, the frozen SUBMIT run.

### 3.10 Audit (BR-10)

| Method | Path | Role | Purpose |
|---|---|---|---|
| GET | `/audit-events?entityType=&entityId=&action=&actorId=&from=&to=&page=&size=` | Any | Timeline, newest first |

`AuditEventResponse`: `id, occurredAt, actor { id, displayName, roles }, action, entityType, entityId,
entityLabel, summary, changes`. Changes come from allow-listed fields only.

Implemented (Phase 8 slice 3): `from` is inclusive and `to` exclusive (ISO-8601 instants); malformed names or a
reversed range → `400 INVALID_FILTER`. SYSTEM events have `actor.id = null`. `entityId` is `null` for session and
workspace events, so workspace ids never leave the server. There is no write, update or delete endpoint.

### 3.11 AI extraction, explanations and assistant (Phase 9; contracts fixed now)

All AI endpoints are workspace-scoped and count against quotas (`429 AI_QUOTA_EXCEEDED`). Without a provider they
return `503 AI_UNAVAILABLE`. None of them changes finance state on its own. **Resolved conflict (2026-11-25):** earlier
text ran extraction on a document of an existing draft; the approved flow is **upload first**, and confirming creates
the draft (business-workflows §3.4).

| Method | Path | Role | Purpose |
|---|---|---|---|
| GET | `/extractions/options` | Any | Available?, simulated?, readings left, bundled samples |
| POST | `/extractions` | C | Upload (multipart `file`) and read it. **201** with the finished result (time limit 20 s) |
| POST | `/extractions/samples/{sampleId}` | C | Read a bundled synthetic sample (demo reader only). **201** |
| GET | `/extractions?reviewStatus=&page=&size=` | Any | Newest first |
| GET | `/extractions/{id}` | Any | Status + schema-validated fields with confidence level (`HIGH`, `MEDIUM`, `LOW`, `UNKNOWN`) and review state |
| GET | `/extractions/{id}/preview` | Any | The document while it waits for review (inline, `CSP: sandbox`) |
| POST | `/extractions/{id}/confirm` | C | The complete reviewed invoice (same request and rules as `POST /invoices`) → `DRAFT` with the document attached |
| POST | `/extractions/{id}/discard` | C | Reject the reading; its file is deleted |
| POST | `/matching-results/{id}/explanation` | Any | Plain-language explanation of existing discrepancies (read-only; outcome unchanged). Always **200**; see below |
| POST | `/assistant/questions` | Any | `{ "question": "<= 500 chars" }` returns `{ answer, sources: [{ entityType, entityId, label }] }`, answered only from workspace data. Always **200** for a valid question; see below |

Confidence values are informational and never skip validation.

Implemented (Phase 9 slice 1, demo reader only): a failed reading is a normal `201` result with `status` `FAILED` or
`TIMED_OUT`, an `errorCode` (`TIMEOUT`, `SCHEMA_INVALID`, `REFUSED`, `TRUNCATED`, `AI_UNAVAILABLE`, `PROVIDER_ERROR`,
`NOT_A_SAMPLE`, `INTERRUPTED`) and a safe message. Too many parallel readings → `503 AI_BUSY`. Reviewing twice → `409
INVALID_STATE`. Each read value is recorded as `ACCEPTED`, `CORRECTED` or `REJECTED` by comparing it with the confirmed
invoice. `simulated: true` marks fixed example results that are not AI.

Implemented (Phase 9 slice 4), **explanations**: unlike the other AI endpoints they never answer `503` or `429`, because a
fixed wording is always available. Response: `{ matchingResultId, source, model, fallback, summary, items: [{ code,
invoiceLine, cause, nextStep }] }`, one item per stored discrepancy in the same order. `source` is `RULES` (fixed sentences
and `BigDecimal` arithmetic on the stored values, no AI) or `AI` (the same explanation reworded, accepted only if it
passes the grounding check). `fallback` says why AI wording was tried but not used: `QUOTA`, `BUSY`, `UNAVAILABLE`,
`NOT_GROUNDED`. A matched run is explained without a provider call. Every request is audited
(`DISCREPANCIES_EXPLAINED` on the invoice); nothing else changes. Configuration: `finpilot.ai.explanation-provider`
`rules` (default) or `claude`; 20 AI-worded explanations per workspace and 500 per day, sharing the daily budget with
readings.

Implemented (Phase 9 slice 5), **assistant**: the question (1–500 characters; line breaks and tabs allowed, other
control and format characters refused with `400`) is first **understood**, then **answered by code**. The response adds
`outcome` (`ANSWERED`, `NOT_FOUND`, `DECLINED`), `intent`, `interpretedBy` (`RULES` or `AI`), `model` and `fallback`
(`QUOTA`, `BUSY`, `UNAVAILABLE`, `NOT_UNDERSTOOD`). Question types: blocked invoices, pending approvals, invoices
overdue or due within 14 days, one invoice, one purchase order, one supplier's invoices; requests to act or to judge
("approve…", "should I pay…") and other topics are `DECLINED` with example questions. Understanding is done by keyword
rules (default) or, with `finpilot.ai.assistant-provider=claude`, by a model that receives only the question and returns
a type and a reference; both are validated, and references are resolved only within the caller's workspace. The answer
and every figure come from the same workspace-scoped read services as the API (amounts per currency, never added across
currencies). Like explanations, it never answers `503` or `429`. Quotas for AI understanding: 30 per workspace, 500 per
day, sharing the daily budget. Audited as `ASSISTANT_QUESTION_ANSWERED` with the question's length and type, not its
text; conversations are not stored (D-L1).

---

### 3.12 AI usage (UI slice U8, ui-design §12.6 D4)

| Method | Path | Role | Purpose |
|---|---|---|---|
| GET | `/ai/usage` | Any | What the AI features of the caller's workspace can still do (display only) |

```json
{ "documentReading": { "mode": "DEMO", "limit": 10, "remaining": 8 },
  "explanations":    { "mode": "RULES", "limit": null, "remaining": null },
  "assistant":       { "mode": "AI", "limit": 30, "remaining": 27 } }
```

`mode`: `AI` when a provider is configured; for document reading `DEMO` (the demo reader, same per-workspace quota)
or `OFF`; for explanations and questions `RULES` (fixed rules answer, no quota, so `limit` and `remaining` are null).
Counts only the caller's own workspace (`AiUsageIT` checks that another workspace's readings do not change it). No
cost, budget or daily figures. The reservation in `AiUsage` still enforces the limits; this endpoint only reports.

### 3.13 Reports (UI slice U9, ui-design §12.6 D2)

| Method | Path | Role | Purpose |
|---|---|---|---|
| GET | `/reports?from=&to=` | Any | Figures about the invoices dated in the period, live from the caller's workspace |

The period is the same as the dashboard's (`InvoicePeriod`: optional ISO dates, inclusive; default the last 8 weeks;
at most 366 days; `400 INVALID_PERIOD`). Every query has the workspace condition; statuses are current; amounts are
fixed-scale strings per currency, never added across currencies. Read-only; there is no export.

```json
{ "from": "2026-10-05", "to": "2026-11-28",
  "totalsByCurrency": [ { "currency": "EUR", "invoices": 1, "totalAmount": "2142.00" } ],
  "status": { "draft": 3, "pendingApproval": 2, "approved": 0, "rejected": 1, "paymentReady": 1 },
  "matching": { "matched": 5, "exception": 2, "notMatched": 0 },
  "exceptionsByReason": [ { "code": "QUANTITY_EXCEEDS_RECEIPTS", "raised": 1, "open": 1 } ],
  "suppliers": [ { "supplierId": "…", "supplierCode": "COPPER-02", "supplierName": "…", "currency": "EUR",
                   "invoices": 1, "totalAmount": "2142.00" } ],
  "approvals": { "decided": 2, "pending": 2, "averageMinutes": 0, "longestMinutes": 0 } }
```

`suppliers`: per supplier and currency, rejected invoices left out, largest first, at most 10 rows. `approvals`: the
period's invoices' requests, submission to decision in whole minutes (null when none was decided). `ReportIT` checks
the seeded figures against plain sums, a period with one moved invoice while another workspace's invoice has the same
date, invalid periods and access.

### 3.14 Work queue (redesign R3)

| Method | Path | Role | Purpose |
|---|---|---|---|
| GET | `/work-queue` | Any | What waits for the identity the visitor is acting as, from the caller's workspace |

```json
{ "today": "2026-11-28", "toDo": 5,
  "overdue":           { "count": 0, "since": null, "totalsByCurrency": [] },
  "dueSoon":           { "count": 0, "since": null, "totalsByCurrency": [] },
  "withAnotherPerson": { "count": 2, "since": "…", "totalsByCurrency": [ { "currency": "GBP", "amount": "742.80" } ] },
  "stages": [ { "key": "INVOICES_BLOCKED", "count": 2, "since": "…",
                "totalsByCurrency": [ { "currency": "EUR", "amount": "2142.00" }, { "currency": "USD", "amount": "567.00" } ] } ] }
```

Stages, only for the roles the identity holds and only when something waits, in workflow order. AP clerk:
`PURCHASE_ORDERS_TO_ISSUE` (drafts; total = sum of lines rounded to 2 decimals), `READINGS_TO_CHECK` (read, not
reviewed; no amount), `INVOICES_TO_MATCH` (drafts not run or outdated), `INVOICES_BLOCKED` (drafts with exceptions),
`INVOICES_TO_SUBMIT` (matched drafts), `INVOICES_TO_REVISE` (rejected), `INVOICES_TO_HAND_OVER` (approved). Approver:
`APPROVALS_TO_DECIDE` (pending, not submitted by this identity, unassigned or assigned to it).
`withAnotherPerson`: pending approval requests this identity cannot decide (all of them without the approver role).
`overdue` / `dueSoon`: open invoices (draft, pending approval, approved) due before today / today to today + 7 (UTC).
`since`: creation for drafts and readings, submission for approval requests, the invoice's last change otherwise
(invoices keep no time per status). The client maps keys to wording and links. `WorkQueueIT` covers clerk, approver,
manager (no own decisions), due dates with closed invoices and another workspace left out, and access.

| GET | `/work-queue/tasks` | Any | The records behind the stages, one row each (the Task list page) |

```json
{ "today": "2026-11-28", "truncated": false,
  "tasks": [ { "kind": "INVOICES_BLOCKED", "recordId": "…", "reference": "AP-000002",
               "supplier": "Copperfield Logistics GmbH", "dueDate": "2026-11-20",
               "amount": { "currency": "EUR", "amount": "2142.00" }, "since": "…" } ] }
```

Same conditions as the stages (shared constants in `WorkQueueService`), so a kind has exactly as many rows as its
stage count. `recordId` is the purchase order, reading, invoice or approval request; `reference` its number (the file
name for a reading); `supplier`, `dueDate` and `amount` are null where they do not apply. Oldest first, at most 200
per kind (`truncated` says when a kind had more). Read-only: the list links to the record, where the action happens
with its usual checks. `WorkQueueIT` checks the rows against the stage counts for clerk, approver and manager, the
approver's rows against the requests they may decide, and that every row belongs to the caller's workspace.

## 4. Authorization matrix

| Capability | AP_CLERK | APPROVER |
|---|---|---|
| Read everything in own workspace | ✅ | ✅ |
| Session: switch actor, reset, end | ✅ | ✅ |
| Suppliers, POs, receipts, invoices: create/edit/transition | ✅ | ❌ 403 |
| Run matching, add exception notes | ✅ | ❌ 403 |
| Submit invoice, revise, mark payment-ready | ✅ | ❌ 403 |
| Approve / reject | ❌ 403 | ✅ (not own submission → 409) |

The Finance Manager holds both columns' permissions. Identity-based maker-checker then prevents approving
their own submissions.

---

## 5. Audit events per endpoint

| Endpoint | Action(s) |
|---|---|
| Start session / switch actor / reset / end | `SESSION_STARTED`, `ACTOR_SWITCHED`, `WORKSPACE_RESET`, `SESSION_ENDED` |
| Suppliers | `SUPPLIER_CREATED`, `SUPPLIER_UPDATED`, `SUPPLIER_DEACTIVATED`, `SUPPLIER_REACTIVATED` |
| Purchase orders | `PO_CREATED`, `PO_UPDATED`, `PO_DRAFT_DISCARDED`, `PO_ISSUED`, `PO_CANCELLED` |
| Receipts | `GOODS_RECEIVED` |
| Invoices | `INVOICE_CREATED`, `INVOICE_UPDATED`, `INVOICE_DRAFT_DISCARDED`, `INVOICE_DOCUMENT_UPLOADED`, `INVOICE_REVISED`, `INVOICE_PAYMENT_READY` |
| Matching / exceptions | `MATCHING_RUN`, `EXCEPTION_OPENED`, `EXCEPTION_RESOLVED`, `EXCEPTION_NOTE_ADDED` |
| Extraction | `AI_EXTRACTION_REQUESTED`, `AI_EXTRACTION_CONFIRMED`, `AI_EXTRACTION_DISCARDED` (counts and filename, never values) |
| Approval | `INVOICE_SUBMITTED`, `INVOICE_SUBMISSION_BLOCKED`, `INVOICE_APPROVED`, `INVOICE_REJECTED` (reason / comment length only; the text stays on the decision) |

Audit rows are written in the **same transaction** as the change. If the change rolls back, so does its
audit, and an audit write failure fails the request. This is consistency over decoupling; asynchronous
events would add a failure window without any benefit at this scale.

---

## 6. Documentation and OpenAPI

**Decision (needs dependency approval in Phase 4):** generate an OpenAPI 3 description from the controllers with
springdoc-openapi, serve Swagger UI only in the local/dev profile, and commit an exported `docs/openapi.json` for the
portfolio. This Markdown contract is the design source until the endpoints exist; once they do, the generated spec
is authoritative and a test fails if it drifts from the committed file.

**Implemented so far (Phase 3):** `POST /demo/sessions`, `GET /demo/session`, `PUT /demo/session/actor`,
`DELETE /demo/session`, `POST /demo/workspace/reset`; **Phase 4:** all six supplier endpoints (§3.3); plus `GET /system/ping` and `GET /actuator/health`. Every error already uses the §2.5 format
with `code` and `requestId`.
