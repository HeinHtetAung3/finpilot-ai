# FinPilot AI — UI/UX Architecture (Phase 2 design proposal)

**Status:** Approved baseline, refreshed for the master roadmap. Implemented so far: landing page (`/`), session
guard, workspace home (`/app`), Workspace settings (`/app/workspace`: countdown, type-to-confirm reset, end demo),
identity switcher, DEMO banner with end-demo, System status (`/system-status`), and **suppliers** (`/app/suppliers`,
`/new`, `/:id`, `/:id/edit`). As implemented, list filters live in the URL query, and on phones the table scrolls
inside its card (card layout deferred to Phase 10).
API contracts are in [api-design.md](api-design.md); workflows are in [business-workflows.md](business-workflows.md).

---

## 1. Goals

1. A recruiter understands the product **within 30 seconds** and completes the happy path in **under 5 minutes** without instructions.
2. It is always obvious that this is a **demo with synthetic data**, and **which identity** the visitor is acting as.
3. Every business outcome is **explainable**: why an invoice is blocked, who approved what and when.
4. The finance UI conventions are credible: right-aligned monetary columns, currency codes, status badges, audit trails.

---

## 2. Routes

| Route | Screen | Session | Notes |
|---|---|---|---|
| `/` | **Demo entry** (landing) | Public | "Try the demo" CTA; existing session → "Continue demo" |
| `/system-status` | System status (Phase 1) | Public | Moved from `/`; linked in the footer |
| `/app` | **Dashboard** | Required | Default after entering the demo |
| `/app/suppliers` | Supplier list | Required | |
| `/app/suppliers/new` | Create supplier | Clerk | |
| `/app/suppliers/:id` | Supplier detail (+ edit mode, deactivate) | Required | |
| `/app/purchase-orders` | PO list | Required | |
| `/app/purchase-orders/new` | Create PO (line editor) | Clerk | |
| `/app/purchase-orders/:id` | PO detail: lines, received/invoiced progress, receipts, actions | Required | |
| `/app/purchase-orders/:id/receive` | Record goods receipt | Clerk | |
| `/app/goods-receipts` | Receipts list | Required | |
| `/app/goods-receipts/:id` | Receipt detail | Required | |
| `/app/invoices` | Invoice list (status + match status filters) | Required | |
| `/app/invoices/new` | Create invoice (PO picker pre-fills lines) | Clerk | |
| `/app/invoices/:id` | Invoice workspace: lines, matching panel, exceptions, approvals, documents, timeline | Required | The central screen |
| `/app/exceptions` | Exception work queue | Required | |
| `/app/exceptions/:id` | Exception detail + notes + "Go to invoice to fix" | Required | |
| `/app/approvals` | Approval queue | Required | |
| `/app/approvals/:id` | Approval review: evidence + approve/reject | Required | |
| `/app/audit` | Audit history (filterable) | Required | |
| `/app/workspace` | Workspace & demo settings: identity, expiry, **reset**, end demo | Required | |
| `/app/extractions` | Upload or pick a sample; readings waiting for review (Phase 9) | Clerk | |
| `/app/extractions/:id` | Extraction review (Phase 9) | Clerk | Side-by-side document preview and fields; Confirm creates the draft |
| `/app/assistant` | Finance assistant (Phase 9) | Required | Also available as a slide-over panel from any page |
| `*` | Not found | — | |

"Clerk" routes are visible to approvers but show a read-only explanation ("Switch to the AP Clerk identity
to create suppliers"). **The UI hides or disables actions for usability only; the server enforces every rule.**

A `RequireSession` layout route calls `GET /demo/session` once. A `401` sends the visitor to `/` with
"Your demo session has ended."

---

## 3. Layout and navigation

```
┌───────────────────────────────────────────────────────────────────────────────┐
│ [DEMO] Synthetic data only — no real payments.  Expires in 3h 42m  [Reset] [End]│  ← DemoBanner
├───────────────────────────────────────────────────────────────────────────────┤
│ FinPilot AI          Acting as: ● Jordan Lee — AP Clerk  [Switch to Approver ▾]│  ← AppHeader + ActorSwitcher
├──────────────┬────────────────────────────────────────────────────────────────┤
│ Dashboard    │  Page title                               [Primary action]     │
│ Suppliers    │  Filters / tabs                                                │
│ Purchase ord.│  Content (table / detail / form)                               │
│ Receipts     │                                                                │
│ Invoices     │                                                                │
│ Exceptions ② │  ← badge with open count                                       │
│ Approvals  ① │  ← badge with pending count                                    │
│ Audit        │                                                                │
│ Workspace    │                                                                │
└──────────────┴────────────────────────────────────────────────────────────────┘
```

- **Desktop:** fixed sidebar. **Mobile (< 768 px):** the sidebar becomes a drawer, tables become stacked cards, and primary actions stay at the bottom.
- **Identity indicator:** a colour-coded badge (clerk teal, approver violet, manager amber) with name and title spelled out in text, so colour is never the only signal.
- **ActorSwitcher:** a menu listing the three identities with their roles, and a confirmation: "Switch to Sam Rivera (Approver)? You'll see approval actions instead of clerk actions." On success the query cache is cleared and the current page is kept.

---

**Visual design (Phase 10, from the supplied mockup):** violet brand colour (`brand-*` tokens on Tailwind violet), Inter,
a navy sidebar with icons (`lucide-react`), white cards with soft shadows, soft status pills, an invoice detail in tabs and
a Matching overview page. Only real data is shown: no trend percentages, notifications or bulk selection.

## 4. Screens

| Screen | Content | Primary actions |
|---|---|---|
| **Demo entry** | Value proposition; what you can try (3 scenario cards); "synthetic data, resets automatically" notice; link to GitHub/docs | **Try the demo** / Continue demo |
| **Dashboard** | KPI cards (pending approval, open exceptions, payment-ready totals **per currency**); "Try these scenarios" checklist with deep links to seeded records; recent activity feed | Role-aware: clerk → "New invoice"; approver → "Review approvals (1)" |
| **Suppliers** | Table: code, name, currency, terms, status; search + status filter | New supplier; row → detail |
| **Supplier detail** | Fields, status, linked POs/invoices counts, audit snippet | Edit, Deactivate/Reactivate (confirm dialog) |
| **PO list / detail** | Detail shows lines with a **progress bar per line** (ordered / received / invoiced) and a receipts list | Issue, Cancel (reason), Receive goods |
| **Receive goods** | Each PO line with remaining qty; enter qty to receive (defaults blank); live over-receipt validation | Post receipt |
| **Invoice create/edit** | Header + lines. Choosing a PO offers "Copy lines from PO". Stated subtotal/tax/total with **live arithmetic hints** ("Lines add up to 1,250.00") | Save draft, Run matching |
| **Invoice detail** | Status + match status badges; **Matching panel** (each rule ✓ or ✗ with expected vs actual); open exceptions; approval history; documents; timeline | Run matching, Submit, Revise, Mark payment-ready |
| **Exceptions queue / detail** | Code, invoice, age, plain-language explanation and the "how to fix" hint per code | Add note, Go to invoice |
| **Approvals queue / review** | Invoice summary, **evidence** (the matching result used at submission), submitter, history | Approve (optional comment), Reject (reason required) |
| **Audit** | Timeline with filters (entity, action, actor, date); each event links to its entity | — |
| **Workspace** | Current identity, expiry countdown, seed version | **Reset workspace** (type-to-confirm), End demo |

### 4.1 Explainability of matching

Every discrepancy code has a UI explanation template:

| Code | Explanation shown | Fix hint |
|---|---|---|
| `QUANTITY_EXCEEDS_RECEIPTS` | "Invoiced 10 but only 6 received and not yet billed." | "Record the remaining receipt on PO-000002, then run matching again." |
| `UNIT_PRICE_MISMATCH` | "Invoice price 105.00 ≠ PO price 100.00 (tolerance 0%)." | "Correct the invoice line if it was mistyped, or ask the supplier for a credit note." |
| `DUPLICATE_INVOICE` | "Same supplier and invoice number as AP-000004." | "Discard this draft." |

Templates for the remaining codes follow the same pattern. They live in one TypeScript map, so the UI and
the docs stay consistent.

---

## 5. Key user flows

### 5.1 First visit → happy path (BRD scenario 1)

```mermaid
flowchart LR
    L[Landing<br/>Try the demo] --> D[Dashboard<br/>scenario checklist]
    D --> I[Seeded draft invoice<br/>on PO-000004, matches]
    I -->|Submit as clerk| S[Toast: submitted<br/>Pending approval]
    S -->|Switch to Approver| Q[Approvals queue ①]
    Q --> R[Review evidence]
    R -->|Approve| A[Approved ✓]
    A -->|Switch to Clerk| P[Mark payment-ready]
    P --> T[Audit timeline shows<br/>every step + actor]
```

### 5.2 Exception resolution (BRD scenario 2)

Dashboard checklist → "Partial receipt" → invoice shows `QUANTITY_EXCEEDS_RECEIPTS`, with the PO link →
receive the remaining 4 → back to the invoice → **Run matching** → exception auto-resolved ✓ → Submit.

### 5.3 Maker-checker demonstration (BRD scenario 6)

The checklist says: *"Switch to Morgan Diaz (Finance Manager). Morgan may approve invoices, but not ones
Morgan submitted."* The seeded invoice submitted by Morgan shows the approve button. Clicking it shows a
clear `409` explanation: "Maker-checker: you submitted this invoice. Another approver must decide." Then
"Switch to Sam Rivera", approve successfully, and the audit timeline shows both identities.

### 5.4 Reset

Workspace → Reset → modal: "This replaces all demo data with a fresh copy. Type RESET to confirm." →
spinner → toast "Workspace reset" → redirect to the dashboard.

---

## 6. UI states

| State | Pattern |
|---|---|
| **Loading** | Skeleton rows/cards matching the final layout (no layout shift). Buttons show a spinner and are disabled during mutations, which prevents double submission. `aria-busy` on regions. |
| **Empty** | Friendly explanation + primary CTA ("No suppliers match 'xyz'. Clear filters" / "No pending approvals. Switch to the clerk and submit an invoice"). |
| **Validation error** | Inline field messages from `errors[]` in the problem response, mapped by `field` path; error summary at the top of the form with links to fields; focus moves to the first invalid field. |
| **Business error (409/422)** | Banner on the form/detail with the server `detail` and, for known `code`s, a tailored message and action (e.g. `VERSION_CONFLICT` → "This record changed. Reload"). |
| **401** | Global handler: clear the cache → landing with "Your demo session ended. Start a new one." |
| **403** | "Your current identity (AP Clerk) can't do this." + **Switch identity** button. |
| **404** | Inline not-found card with a link back to the list. Same message for foreign IDs. |
| **429 / 503** | "Too many requests, try again in N s" / "Demo is busy, please try again shortly." |
| **Network/offline** | Retry button; the header connectivity indicator turns red. |
| **Success** | Toast (`role="status"`) with a link to the affected record; detail views refresh from the server (no optimistic money updates). |

---

## 7. Frontend architecture

| Concern | Proposal | Status |
|---|---|---|
| Folders | `src/features/<module>/` (api.ts, hooks, pages, components) — matches backend modules | Agreed pattern (Phase 1) |
| Data fetching | **TanStack Query**: caching, request de-duplication, mutation → cache invalidation, retry policy, consistent loading/error states | ✅ Approved and in use (Phase 4) |
| Forms | **React Hook Form + Zod**: dynamic line-item arrays, field-level errors, schema reuse for the request types | ✅ Approved and in use (Phase 4) |
| HTTP | Extend Phase 1 `apiClient`: add POST/PUT/DELETE, attach `X-CSRF-Token` from the in-memory session store, map problem details to typed errors, 401 interception | Existing code |
| Session state | A small `SessionProvider` (React context) holding `SessionResponse`. The CSRF token lives in memory only, never in localStorage. | — |
| Money display | `Intl.NumberFormat` with `currency` from the record. Values stay **strings** from the API; no float arithmetic. Live hints use a tiny decimal helper on integer minor units. | — |
| Types | Hand-written DTO types in `src/types/` initially; later generated from OpenAPI if springdoc is approved | — |
| Testing | Vitest + Testing Library for components; **Playwright** E2E for the happy path, maker-checker and reset (installs a browser, needs approval) | Partly approval |

**Alternative considered:** Redux Toolkit / RTK Query. Rejected as heavier than needed. Server state is
the dominant concern here, and that's exactly TanStack Query's job.

## 8. Accessibility and responsiveness

- Semantic HTML: `<table>` with `<th scope>` for data, `<dl>` for detail fields, landmarks (`banner`, `nav`, `main`).
- All actions are keyboard reachable. Dialogs trap focus and restore it on close. Visible focus rings.
- Status is never colour-only (text label in every badge). WCAG AA contrast.
- Monetary columns are right-aligned with tabular numerals (`font-variant-numeric: tabular-nums`).
- Breakpoints: mobile-first; data tables collapse to cards below `md`.
- Live regions announce toasts and the identity switch.

## 9. Matching comparison screen (Phase 7)

The invoice detail's **Matching** tab shows one row per invoice line with three aligned columns:
**PO** (ordered qty, unit price), **Receipts** (received qty, already billed, available) and **Invoice** (qty, unit
price), plus a status cell per rule (pass / fail with the reason code and the explanation from §4.1). Header-level
checks (supplier, currency, totals, duplicate) appear above the table. A run selector shows earlier runs (immutable
history); "Run matching" and "Fix data" links appear only for clerks on drafts.

## 10. AI screens (Phase 9)

**Extraction review:** two panes, the document preview (left) and the extracted fields (right). Each field shows its
value, a confidence badge (High / Medium / Low / Unknown, as text, not colour alone) and is editable. Low/unknown
fields are highlighted and must be looked at before **Confirm** is enabled. A banner states: "AI suggestions: you are
responsible for the values you confirm." Discard returns to manual entry. States: extracting (progress), failed
("AI unavailable, continue manually"), quota exhausted (same fallback), confirmed (link to the invoice).

**Finance assistant:** a chat panel with example questions ("Which invoices are blocked and why?"). Answers cite
their sources as links to records in the workspace. Clear limits: it answers only about this demo workspace, cannot
perform actions and may be wrong. States: thinking, answer, refused (out of scope), quota reached, unavailable. Input
is limited to 500 characters; the conversation is not stored beyond the page.

Both screens are optional: every workflow remains fully usable without AI.

## 11. Not in scope

Charts beyond KPI cards, dark mode, multi-language UI.
