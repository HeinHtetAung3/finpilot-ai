# FinPilot AI — Business Workflows (Phase 2 design proposal)

**Status:** Approved baseline (Phase 2), refreshed for the Phase 1–11 master roadmap — refreshed items await re-approval.
Demo sessions, identities, roles and audit are implemented (Phase 3); finance modules are not yet implemented.
**Baseline:** [business-requirements.md](business-requirements.md) (BR-xx), [architecture.md](architecture.md).
**Convention:** Items marked **ASSUMPTION** are proposed business rules that need your confirmation.
Rules are numbered `WF-xx` and traced to `BR-xx`.

Related designs: [database-design.md](database-design.md) · [security-design.md](security-design.md) ·
[api-design.md](api-design.md) · [ui-design.md](ui-design.md) · [phase-2-implementation-plan.md](phase-2-implementation-plan.md)

---

## 1. End-to-end workflow

```mermaid
flowchart LR
    S[Supplier<br/>ACTIVE] --> PO[Purchase order<br/>DRAFT → ISSUED]
    PO --> GR[Goods receipt<br/>posted, immutable]
    GR --> PO2[PO<br/>PARTIALLY_RECEIVED / RECEIVED]
    PO --> INV[Invoice<br/>DRAFT]
    INV --> M{Three-way<br/>matching}
    GR -.cumulative received qty.-> M
    M -- discrepancies --> EX[Exceptions OPEN<br/>invoice match = EXCEPTION]
    EX -- fix data + rerun --> M
    M -- no blocking issues --> SUB[Submit<br/>AP_CLERK]
    SUB --> AR[Approval request<br/>PENDING]
    AR -- approve<br/>APPROVER ≠ submitter --> AP[Invoice APPROVED]
    AR -- reject + reason --> RJ[Invoice REJECTED]
    RJ -- revise --> INV
    AP -- mark payment-ready<br/>AP_CLERK --> PR[PAYMENT_READY<br/>status only, no payment]
```

Every step runs inside the visitor's own **demo workspace** and writes an **audit event** in the same
database transaction as the change (BR-10).

### Actors

| Actor | Can do | Cannot do |
|---|---|---|
| `AP_CLERK` | Manage suppliers, POs, receipts, invoices; run matching; add exception notes; submit; revise rejected invoices; mark approved invoices payment-ready | Approve or reject anything |
| `APPROVER` | View everything; approve or reject pending approval requests | Create or change suppliers, POs, receipts or invoices; submit |
| `SYSTEM` | Seed, reset and expire workspaces | Is never a selectable identity |

Both roles can read all records in their workspace. **ASSUMPTION:** `DEMO_VIEWER` (BRD §2, optional) is
dropped from the MVP because the seeded identities already cover exploration.

**Seeded identities (ASSUMPTION):** an actor holds one or more roles.

| Identity (fictional) | Roles | Why it exists |
|---|---|---|
| Jordan Lee, AP Clerk | `AP_CLERK` | Maker |
| Sam Rivera, Approver | `APPROVER` | Checker |
| Morgan Diaz, Finance Manager | `AP_CLERK` + `APPROVER` | Realistic small-team role that may both enter and approve, **but never approve their own submission**. Without such an identity, the role check alone would make self-approval impossible, so the identity rule could never be demonstrated. |

Maker-checker is enforced twice:
- by **role**: only an approver can decide
- by **identity**: the deciding actor must differ from the submitting actor

See [security-design.md §7](security-design.md#7-maker-checker-separation).

---

## 2. Entities and relationships

```mermaid
flowchart TB
    WS[Demo workspace] --> ACT[Demo actors]
    WS --> SUP[Supplier]
    SUP --> PO[Purchase order]
    PO --> POI[PO item]
    PO --> GR[Goods receipt]
    GR --> GRI[Receipt item] --> POI
    SUP --> INV[Invoice]
    PO --> INV
    INV --> INVI[Invoice item] --> POI
    INV --> DOC[Invoice document]
    INV --> MR[Matching result] --> MD[Discrepancy]
    INV --> EXC[AP exception] --> EXN[Exception note]
    INV --> APR[Approval request] --> APD[Approval decision]
    WS --> AUD[Audit log]
```

| Entity | Purpose | Key relationships |
|---|---|---|
| Demo workspace | Isolation boundary for one visitor's synthetic data | Owns every business record |
| Demo actor | Clerk or approver identity inside a workspace | Recorded on every change and decision |
| Supplier | Fictional vendor | Has many POs and invoices |
| Purchase order and items | What was ordered, at what price | Belongs to one supplier; one currency |
| Goods receipt and items | What physically arrived | Belongs to one issued PO; each item points to one PO item |
| Invoice and items | What the supplier bills | One supplier, at most one PO; each item points to one PO item |
| Invoice document | Uploaded synthetic PDF or image (metadata only in the database) | Belongs to an invoice |
| Matching result and discrepancies | Immutable record of one matching run and what it found | Belongs to an invoice |
| AP exception | Blocking issue that must be cleared before submission | Opened and cleared by matching runs |
| Approval request and decision | Maker-checker workflow | One `PENDING` request per invoice at a time; at most one decision per request |
| Audit log | Append-only business event trail | References the actor and the entity |

**Naming decision:** the business "Exception" is called **AP exception** in code (`ap_exceptions` table,
`ExceptionCase` class, `exceptioncase` package). This avoids clashing with `java.lang.Exception` and
with error handling. It differs from the illustrative `exceptions` table name in `architecture.md`.

---

## 3. Lifecycles

### 3.1 Supplier

```mermaid
stateDiagram-v2
    [*] --> ACTIVE: create
    ACTIVE --> INACTIVE: deactivate
    INACTIVE --> ACTIVE: reactivate
```

- **WF-01 (BR-03):** `supplier_code` is unique per workspace: uppercase letters, digits and `-`, 3–20 characters.
- **WF-02 (BR-03):** Suppliers are never hard-deleted. Deactivation keeps every historical PO and invoice reference.
- **WF-03:** New POs and invoices require an `ACTIVE` supplier. Existing documents of an inactive supplier can still be completed.
- **WF-04 ASSUMPTION:** Contact e-mails must use reserved example domains (`example.com`, `example.org`, `*.test`). This prevents real addresses from appearing in synthetic data (BR-15).

### 3.2 Purchase order

```mermaid
stateDiagram-v2
    [*] --> DRAFT: create
    DRAFT --> DRAFT: edit
    DRAFT --> [*]: discard draft
    DRAFT --> ISSUED: issue
    ISSUED --> PARTIALLY_RECEIVED: receipt (some qty)
    ISSUED --> RECEIVED: receipt (all qty)
    PARTIALLY_RECEIVED --> RECEIVED: receipt (remaining qty)
    ISSUED --> CANCELLED: cancel (no receipts yet)
```

- **WF-10 (BR-04):** A draft needs at least one line. Quantity > 0, unit price ≥ 0, one currency per PO.
- **WF-11 (BR-04):** Issuing freezes the header and lines. **ASSUMPTION:** issued lines are immutable in the MVP; there is no change-order workflow.
- **WF-12:** A PO can be cancelled only while `ISSUED` with no receipts, and the reason is required. Discarding is only possible for drafts.
- **WF-13:** PO numbers are generated by the server per workspace (`PO-000001`) so they are always unique and readable.
- **WF-14:** The status is derived from receipts: every line fully received → `RECEIVED`; any quantity received → `PARTIALLY_RECEIVED`.

### 3.3 Goods receipt

- **WF-20 (BR-05):** Receipts are allowed only against `ISSUED` or `PARTIALLY_RECEIVED` POs.
- **WF-21 (BR-05):** For each line, cumulative received quantity ≤ ordered quantity. Over-receipt is rejected (`OVER_RECEIPT`) and the whole receipt is refused.
- **WF-22:** Partial receipts are allowed: several receipts per PO, each covering any subset of lines.
- **WF-23 ASSUMPTION:** Receipts are immutable once posted. Returns and reversals are deferred, as the BRD allows.
- **WF-24:** Posting a receipt marks the matching result as `OUTDATED` on every `DRAFT` invoice linked to that PO.

### 3.4 Invoice

The BRD's single state machine mixes the workflow with the matching outcome. As BRD §4 suggests, they are
split into two fields:

- **`status`** (workflow): `DRAFT → PENDING_APPROVAL → APPROVED | REJECTED`, `APPROVED → PAYMENT_READY`, `REJECTED → DRAFT` (revise)
- **`match_status`** (latest deterministic check): `NOT_RUN | MATCHED | EXCEPTION | OUTDATED`

```mermaid
stateDiagram-v2
    [*] --> DRAFT: create (manual or confirmed AI extraction)
    DRAFT --> DRAFT: edit / run matching
    DRAFT --> [*]: discard draft
    DRAFT --> PENDING_APPROVAL: submit (matching re-run = MATCHED)
    PENDING_APPROVAL --> APPROVED: approve (APPROVER ≠ submitter)
    PENDING_APPROVAL --> REJECTED: reject (reason required)
    REJECTED --> DRAFT: revise (AP_CLERK)
    APPROVED --> PAYMENT_READY: mark payment-ready (AP_CLERK)
```

BRD `REVIEW_REQUIRED` is covered by AI extraction (Phase 9). An extraction result stays outside the invoice
table until a human confirms it and creates a `DRAFT`. AI output therefore never becomes an invoice on its
own (BR-13), and invoices need no `REVIEW_REQUIRED` status.

- **WF-30 (BR-06):** Only `DRAFT` invoices can be edited or discarded. All other states are read-only.
- **WF-31 (BR-06):** **Revision workflow:** `REJECTED → DRAFT` increments `revision`. Earlier approval requests and decisions stay unchanged as history.
- **WF-32 ASSUMPTION:** `APPROVED` and `PAYMENT_READY` are final. Correcting them would need a credit note, which is out of scope.
- **WF-33 ASSUMPTION:** `PAYMENT_READY` is set by an explicit AP_CLERK action, not automatically on approval. That keeps "approved" and "released to payment" visibly separate. No payment is ever created (BR-15).
- **WF-34:** An invoice has one supplier, one currency and at most one PO (`NULL` in draft gives `PO_NOT_FOUND`). Every line references one PO line of that PO.
- **WF-35:** Editing a draft whose `match_status` is not `NOT_RUN` sets it to `OUTDATED`.
- **WF-36 (BR-06):** Documents: PDF, PNG or JPEG only, ≤ 5 MB (**ASSUMPTION**), magic bytes checked, stored privately. Details are in [security-design.md §10](security-design.md#10-file-upload-rules).

### 3.5 AP exception

```mermaid
stateDiagram-v2
    [*] --> OPEN: matching run finds blocking discrepancy
    OPEN --> OPEN: same discrepancy found again / note added
    OPEN --> RESOLVED: later matching run no longer finds it
```

- **WF-40 (BR-08):** At most one `OPEN` exception exists per (invoice, code, invoice line).
- **WF-41 (BR-08):** Exceptions are resolved **only by correcting data and re-running matching**. A manual "mark resolved" would let users bypass the controls.
- **WF-42 ASSUMPTION:** Waivers (`WAIVED`) are **deferred**, as BRD §9 recommends. The status is not added to the schema until waivers are designed.
- **WF-43:** Clerks can add notes, which are required text and audited, to document the investigation (BR-08 "actions require reasons").
- **WF-44:** An invoice with any `OPEN` blocking exception cannot be submitted or approved.

### 3.6 Approval request

```mermaid
stateDiagram-v2
    [*] --> PENDING: submit
    PENDING --> APPROVED: approve
    PENDING --> REJECTED: reject (reason)
```

- **WF-50 (BR-09):** Submission requires all of these:
  - status `DRAFT`
  - required fields valid
  - a matching run **inside the submit transaction** that returns `MATCHED`
  - no `OPEN` exceptions
- **WF-51 (BR-09):** Only one `PENDING` request may exist per invoice. Each request gets at most one decision, and decisions are immutable.
- **WF-52 (BR-09):** The decider must be an `APPROVER` and must not be the submitting actor. This is checked by the service and by a database `CHECK`.
- **WF-53 (BR-09):** Rejecting needs a reason of 10–500 characters. Approving takes an optional comment.
- **WF-54:** A second decision on the same request gets `409 Conflict`. Concurrent decisions are serialised by a row lock and a unique constraint.

---

### 3.7 Matching status (lifecycle of an invoice's deterministic check)

```mermaid
stateDiagram-v2
    [*] --> NOT_RUN: invoice created
    NOT_RUN --> MATCHED: run matching, no discrepancies
    NOT_RUN --> EXCEPTION: run matching, blocking discrepancies
    MATCHED --> OUTDATED: draft edited / receipt posted on its PO
    EXCEPTION --> OUTDATED: draft edited / receipt posted on its PO
    OUTDATED --> MATCHED: re-run matching
    OUTDATED --> EXCEPTION: re-run matching
    EXCEPTION --> MATCHED: data corrected + re-run
```

- **WF-60:** Every run creates an immutable `matching_results` row: run number, rule version, tolerance used,
  timestamp, the inputs it saw and its discrepancies. Re-running never edits an earlier result.
- **WF-61:** Submission re-runs matching inside the submit transaction, so a stale `MATCHED` can never be submitted.
- **WF-62:** `match_status` only changes while the invoice is `DRAFT`; afterwards the last result is frozen as the
  approval evidence.

### 3.8 Payment-ready

`PAYMENT_READY` is a **status only** (BR-15). It is set by an AP clerk on an `APPROVED` invoice, is final, and
creates no payment order, file, transfer or supplier message.

### 3.9 Prohibited operations (rejected by the backend, not just hidden in the UI)

| Entity | Prohibited | Response |
|---|---|---|
| Supplier | Hard delete; reusing a `supplier_code` in the same workspace; new PO/invoice for an `INACTIVE` supplier | 405 (no endpoint) / 409 / 422 |
| Purchase order | Editing or deleting once `ISSUED`; issuing without lines or with an inactive supplier; cancelling after any receipt; receiving on `DRAFT`/`CANCELLED`/`RECEIVED` | 409 / 422 |
| Goods receipt | Editing or deleting a posted receipt; receiving more than ordered (cumulative); lines from another PO | 405 / 422 |
| Invoice | Editing or discarding anything but a `DRAFT`; submitting with open blocking exceptions or failed matching; revising anything but `REJECTED`; payment-ready before `APPROVED` | 409 / 422 |
| Exception | Manual "resolve" or waiver (MVP); notes on another workspace's exception | 405 / 404 |
| Approval | Deciding as a non-approver; approving one's **own** submission; a second decision on the same request; deciding a non-`PENDING` request | 403 / 409 |
| Any record | Reading or changing another workspace's data; supplying `workspaceId` in a request | 404 / 400 |
| Payments | Any real payment, transfer or supplier notification | Not implemented by design |

## 4. Three-way matching rules (BR-07)

Matching is a **pure, deterministic function**. It reads a snapshot of the invoice, its PO and receipt
totals, and returns discrepancies. It never calls AI.

`rules_version = 1`. Every run stores its inputs (`input_snapshot`), so a past result can be explained even
after the data has changed.

| # | Rule | Discrepancy code | Severity |
|---|---|---|---|
| M1 | The invoice links to a PO | `PO_NOT_FOUND` | Blocking |
| M2 | The PO is `ISSUED`, `PARTIALLY_RECEIVED` or `RECEIVED` | `PO_NOT_ISSUED` | Blocking |
| M3 | Invoice supplier = PO supplier | `SUPPLIER_MISMATCH` | Blocking |
| M4 | Invoice currency = PO currency | `CURRENCY_MISMATCH` | Blocking |
| M5 | Every invoice line maps to a line of **this** PO | `LINE_NOT_FOUND` | Blocking |
| M6 | PO line has received quantity > 0 | `MISSING_GOODS_RECEIPT` | Blocking |
| M7 | Invoiced qty ≤ **unbilled received qty** (see below) | `QUANTITY_EXCEEDS_RECEIPTS` | Blocking |
| M8 | Invoice unit price = PO unit price (0% tolerance, compared by `BigDecimal.compareTo`) | `UNIT_PRICE_MISMATCH` | Blocking |
| M9 | Σ line amounts = subtotal, and subtotal + tax = total | `TOTAL_MISMATCH` | Blocking |
| M10 | No other non-rejected invoice exists with the same supplier and normalised number | `DUPLICATE_INVOICE` | Blocking |

All MVP discrepancies are blocking. The `WARNING` severity exists in the schema for later, non-blocking rules.

**Unbilled received quantity (prevents double billing, BRD §9):**

```
unbilled(poLine) = Σ received qty(poLine)
                 − Σ invoiced qty(poLine) on OTHER invoices in PENDING_APPROVAL, APPROVED, PAYMENT_READY
```

Drafts don't reserve quantity. Reservation happens when an invoice is submitted. Submission locks the PO
row, so two invoices can't both claim the same received quantity.

**Invoice number normalisation (M10):** uppercase, then remove everything except `A–Z` and `0–9`, so that
`inv-001 / 2026` becomes `INV0012026`. **ASSUMPTION:** leading zeros are kept, because `INV-01` and `INV-1`
may really be different invoices.

### 4.1 Money, currency and rounding (BRD §9 decisions)

| Topic | Proposal |
|---|---|
| Currencies | **ASSUMPTION:** `USD`, `EUR`, `GBP` only. All have 2 minor units, which avoids zero-decimal (JPY) and 3-decimal (BHD) cases in the MVP. No FX conversion. |
| Amount precision | Amounts `NUMERIC(19,2)`; unit prices `NUMERIC(19,4)`; quantities `NUMERIC(12,3)` |
| Line amount | `round(quantity × unit_price, 2, HALF_UP)` computed by the server. Clients never send line amounts. |
| Tax | **ASSUMPTION:** PO lines are net of tax. Each invoice header has one `tax_amount` entered by the clerk; there is no rate calculation. Matching compares net line values plus the arithmetic in M9. |
| Totals on invoices | The clerk enters `subtotal_amount`, `tax_amount` and `total_amount` exactly as printed on the invoice. Rule M9 checks them against line amounts, which is how real AP catches supplier arithmetic errors. |
| Rounding mode | `HALF_UP` ("commercial rounding"). The alternative `HALF_EVEN` is documented but not used. |
| Java | `BigDecimal` only; values are compared with `compareTo`, never `equals`, because `equals` also compares scale. |
| JSON | Amounts and quantities are sent as **strings** (`"1250.00"`) to avoid JavaScript floating-point loss. |

---

## 5. Workspace-level workflows

| Workflow | Summary | Details |
|---|---|---|
| Start demo | "Try Demo" creates a workspace, three identities, the seed data and a session in one transaction | [security-design.md §3](security-design.md#3-session-lifecycle) |
| Switch identity | Clerk ⇄ approver; audited; rotates the session token | [security-design.md §6](security-design.md#6-safe-demo-role-switching) |
| Reset | Atomically replaces the workspace with a freshly seeded one | [security-design.md §9](security-design.md#9-workspace-reset-and-audit-preservation) |
| Expiry | The workspace and session expire; a cleanup job deletes the data | [security-design.md §8](security-design.md#8-expiration-and-cleanup) |

### 5.1 Synthetic seed (BR-02)

**Framework (implemented, Phase 3 task 3.5):** each module contributes a `WorkspaceSeeder` (unique `order()`,
deterministic content, dates relative to the workspace creation day). `WorkspaceSeedService` runs them in the
transaction that creates the workspace and records one `WORKSPACE_SEEDED` audit event by SYSTEM. Changing seed content
bumps `WorkspaceSeedService.SEED_VERSION`, which is stored on every workspace.

| Seed version | Seeders (order) | Content | Status |
|---|---|---|---|
| 1 | `identities` (100) | Jordan Lee (AP Clerk), Sam Rivera (Approver), Morgan Diaz (Finance Manager) | ✅ implemented |
| 2 | + `suppliers` (200) | HARBOR-01 (GBP), COPPER-02 (EUR), BLUEPEAK-03 (USD), ORBIT-04 (USD, inactive) | ✅ implemented |
| 3–6 | + POs/receipts (300), invoices (400), matching/exceptions (500) | Rows below | ✅ implemented (Phases 5–7) |
| 7 | + `approvals` (600) | AP-000004 (submitted by Jordan Lee) and AP-000005 (submitted by Morgan Diaz) on PO-000001, both `PENDING_APPROVAL` | ✅ implemented (Phase 8) |
| 8 | + full lifecycle | PO-000006 (Bluepeak, USD) fully received (GR-000005); AP-000006 approved by Sam Rivera and payment-ready, AP-000007 rejected by Sam Rivera with a reason, ready to revise. Visitor numbering starts at PO-000007, GR-000006, AP-000008 | ✅ implemented (Phase 10, `V14`) |

**Target content** once all modules exist (**ASSUMPTION**), so every BRD §8 scenario can be run immediately:

| Seeded record | Demonstrates |
|---|---|
| 4 suppliers (3 active, 1 inactive), e.g. "Northwind Office Supplies Ltd. (fictional)" | Supplier list, deactivation |
| PO-000001 fully received + invoice `PENDING_APPROVAL`, submitted by Jordan Lee | Approver can decide immediately |
| PO-000004 fully received + draft invoice that matches cleanly | Clerk can submit immediately (scenario 1) |
| Invoice `PENDING_APPROVAL` submitted by Morgan Diaz | Morgan cannot approve it, Sam can (scenario 6) |
| PO-000002 qty 10, received 6 + draft invoice qty 10 with an open `QUANTITY_EXCEEDS_RECEIPTS` exception | Scenario 2 |
| PO-000003 + draft invoice with price 105.00 vs 100.00 and an open `UNIT_PRICE_MISMATCH` exception | Scenario 3 |
| A `PAYMENT_READY` invoice and a `REJECTED` invoice (seed v8: AP-000006, AP-000007) | Every status from the start; revising a rejection |
| A draft PO | Issue flow |

All names are invented, all e-mails use `example.com`, and all amounts are synthetic.

---

## 6. Open business decisions (need your confirmation)

| ID | Decision | Proposal |
|---|---|---|
| BD-1 | Allowed currencies | USD, EUR, GBP |
| BD-2 | Tax model | Invoice-header `tax_amount`; PO net of tax |
| BD-3 | Rounding | HALF_UP to 2 decimals per line |
| BD-4 | Partial invoicing | Allowed; quantity is reserved at submission (unbilled received qty) |
| BD-5 | Price tolerance | Global 0% (no per-supplier configuration in MVP) |
| BD-6 | Waivers | Deferred; exceptions clear only by data correction + rerun |
| BD-7 | Rejected invoices | `REJECTED → DRAFT` revision; history kept |
| BD-8 | Payment-ready | Explicit clerk action after approval |
| BD-9 | Issued PO changes | Immutable; no change orders |
| BD-10 | Receipt corrections | Immutable; no returns in MVP |
| BD-11 | Document limits | PDF/PNG/JPEG, ≤ 5 MB, 1–3 per invoice |
| BD-12 | `DEMO_VIEWER` role | Dropped for MVP |
| BD-13 | Invoice number normalisation | Uppercase alphanumerics, keep leading zeros |
| BD-14 | Reset and audit | Old workspace and its audit are discarded; reset recorded in the new workspace and the operational log |
| BD-15 | Seeded identities | Three: AP Clerk, Approver, Finance Manager (both roles; cannot approve own submissions) |
| BD-16 | Demo lifetimes | Session idle 60 min, absolute 4 h; workspace deleted 1 h after expiry; cap 300 active workspaces |
| BD-17 | Document preview | Serve PDF/PNG/JPEG previews inline with `Content-Security-Policy: sandbox` and `nosniff` (download stays `attachment`) |
| BD-18 | Price tolerance storage | Each matching result stores the tolerance it used (0.00% in MVP), so future policy changes stay explainable |
| BD-19 | AI provider | Claude Haiku 5.5, chosen 2026-11-25 after a comparison ([ai-provider-comparison.md](ai-provider-comparison.md)); the code only depends on a provider interface |

## 7. Differences from the baseline documents

| Baseline | This proposal | Reason |
|---|---|---|
| BRD §4 single invoice state machine | `status` + `match_status` | BRD §4 explicitly allows the split; it simplifies transitions |
| BRD `REVIEW_REQUIRED` invoice status | Lives on the AI extraction record | AI output never becomes an invoice before human confirmation |
| BRD `exception` / architecture `exceptions` table | `ap_exceptions`, `ExceptionCase` | Avoids `java.lang.Exception` clash |
| BRD / master roadmap code `MISSING_RECEIPT` / `MISSING_GOODS_RECEIPT` | `MISSING_GOODS_RECEIPT` | Aligned with the master roadmap (Phase 7) |
| BRD `DEMO_VIEWER` (optional) | Not in MVP | Two identities suffice |
| Earlier roadmap numbering | Phase 1–11 master roadmap (development-roadmap.md) | Demo security is Phase 3, suppliers Phase 4, AI Phase 9 |
