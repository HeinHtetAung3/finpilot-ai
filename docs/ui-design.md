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
│ Demo workspace                              ● API connected   (JL) Jordan Lee ▾│  ← AppHeader + ProfileMenu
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
- **ProfileMenu** (top right, replaced the `ActorSwitcher` select on request, 2026-12-01): a button with the identity's initials in its colour, plus name and title from `sm` up (phones show the initials; the button's accessible name always says "Acting as Jordan Lee, AP Clerk"). Its panel holds, in order: the identity and workspace time left; **Act as**, the three identities as radio choices, each switch with a confirmation: "Switch to Sam Rivera (Approver)? You'll see approval actions instead of clerk actions." (on success the query cache is cleared and the current page is kept); **Appearance** System / Dark / Light; Workspace settings and System status links; **End demo** with the same confirmation as the banner. It closes on Escape (focus back on the button), a click outside or any page change. Before a demo the header keeps the System status link and the Sun/Moon theme button.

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

---

## 12. Premium UI specification and roadmap (approved 2026-11-28)

Source: the "FinPilot AI — Premium UI/UX design & implementation" brief and the supplied screen mockup. This section
audits the current frontend against the brief, fixes the design system and lists what is missing. **Nothing below is
built until it is approved**; the existing business rules (§4.1, §5, business-workflows) are not changed by it.

### 12.1 Audit of the current frontend (as of commit `258604d`)

| Area | State |
|---|---|
| Stack | React 19, TypeScript, Vite 8, Tailwind 4, React Router (data router, per-feature lazy chunks), TanStack Query, React Hook Form + Zod, Vitest, Playwright. Approved UI dependencies: `lucide-react` 1.72.0, `@fontsource-variable/inter` 5.3.0. No component library. |
| Shell | Navy sidebar with icons and counts (`AppNav`), phone drawer, top bar with API status and the profile menu (`AppHeader`, `ProfileMenu`), demo banner, assistant panel on every page, skip link, page titles. Sidebar is fixed from `md` up; it does not collapse on tablets. |
| Shared components | `Brand`, `AppNav`, `AppHeader`, `ProfileMenu`, `ConnectivityIndicator`, `DemoBanner`, `DocumentPreview`, `Feedback` (`LoadingBlock`, `ErrorBlock`, `EmptyState`, `ReadOnlyNotice`), `FormField`, `StatusBadge`, `Tabs`. (The dashboard `BarChart`/`Donut` were removed on 2026-12-01 when Reports became tables.) |
| Repeated patterns that should be components | Page headers (every page), pagination (8 copies), search + filter forms (5), data tables with phone cards (6), `window.confirm` for destructive actions (9 places), dates formatted ad hoc (26 `toLocale…` calls), success messages written inline (no toasts), "← Back" links instead of breadcrumbs. |
| API clients | Session, system, suppliers, purchase orders, goods receipts, invoices (+ documents), matching (+ explanation), exceptions, approvals, audit, extractions, assistant, dashboard. |
| Screens | All 14 screens of the brief exist except **Reports & analytics**. Details per screen in §12.4. |

### 12.2 Design tokens (from the brief)

Defined once in `index.css` (`@theme`) and used by name; components never use raw colour values.

| Token | Value | Use |
|---|---|---|
| `sidebar` / `sidebar-2` | `#101B36` / `#172544` | Sidebar background / hover and active surfaces |
| `brand` (600) / `brand-hover` (700) | `#6D4AFF` / `#5937DE` | Primary buttons, links, active navigation, focus rings; a full 50–950 scale is derived around `#6D4AFF` |
| `accent` | `#2563EB` | Secondary emphasis, informational charts |
| `page` | `#F7F9FC` | Page background |
| `card` | `#FFFFFF` | Cards, tables, dialogs |
| `ink` / `ink-muted` | `#172033` / `#667085` | Primary and secondary text (both ≥ 4.5:1 on `page` and `card`) |
| `line` | `#E5EAF2` | Borders and dividers |
| `success` / `warning` / `danger` / `info` | `#16A34A` / `#D97706` / `#DC2626` / `#2563EB` | Status pills, alerts, chart series; always with a text label |

**Typography:** Inter. Page title 24/32 semibold (28/36 from `lg`); section title 18/28 semibold; card heading 14/20 semibold;
body 14/20; table 13–14/20; supporting 12/16. Numbers in tables and cards use tabular figures.
**Spacing and shape:** 4 px grid; page padding 16 px (phone) / 24 px (from `md`); cards 16–20 px padding, 16 px radius,
1 px `line` border and a soft shadow; controls 8 px radius, 36–40 px high.
**Motion:** colour and shadow transitions of 150 ms only; respects `prefers-reduced-motion`; no decorative animation.

### 12.3 Component inventory and architecture

`src/components/ui/` holds the generic, data-free building blocks; feature folders keep data fetching and business
wording. Every component is typed, keyboard-usable and has a Vitest test.

| Component | Status | Notes |
|---|---|---|
| `AppSidebar` | Exists as `AppNav` + layout; **add** collapse to an icon rail on tablets (`md`–`lg`), state remembered per browser | |
| `AppHeader` | Exists; **add** breadcrumbs slot and the workspace indicator | |
| `DemoWorkspaceSelector` | **New, as an indicator, not a selector**: a visitor owns exactly one workspace (security-design §9). Shows the synthetic workspace label, seed version and time left, links to Settings | Deviation from the brief, see §12.6 |
| `DemoRoleSelector` | Exists as the Act as choices in `ProfileMenu` (identity colour + confirmation) | Restyle only |
| `PageHeader`, `Breadcrumbs` | **New**; replace per-page headers and "← Back" links | |
| `StatCard` | Exists inside the dashboard; **extract** for dashboard, matching, reports | |
| `StatusBadge` | Exists; **move** to tokens | |
| `DataTable` | **New**: typed columns, header labels reused as phone card labels, sortable headers where the API sorts, row links, empty and loading rows | Replaces 6 hand-written tables |
| `SearchInput`, `FilterBar` | **New**; the search icon pattern already exists in 3 lists | |
| `Pagination` | **New**; replaces 8 copies | |
| `EmptyState`, `LoadingSkeleton`, `ErrorState` | Exist as `Feedback`; **add** skeleton rows for tables and cards | |
| `ConfirmDialog` | **New**, accessible modal (focus trap, Escape, return focus); replaces the 9 `window.confirm` calls; type-to-confirm variant for reset | |
| `FormField` | Exists | |
| `CurrencyDisplay`, `DateDisplay` | **New** wrappers over `formatMoney` and one date/time format (relative "2 h ago" with the exact time in a tooltip and `<time>`) | |
| `ToastNotifications` | **New**, no library: polite live region, auto-dismiss, success messages after create/save/submit/decide/reset | |
| `ActivityTimeline` | **New**; used by audit, invoice audit trail, exception and approval history, dashboard activity | |
| Charts | None since 2026-12-01: on request, Reports shows numbers and tables only (headline figures, pill-labelled count tables with totals rows, week tiles); no chart library either | — |

### 12.4 Screens: existing vs. missing

| # | Screen | Exists | Missing against the brief |
|---|---|---|---|
| 1 | Landing | Hero, CTA, 4 feature cards | Workflow visualisation (PO → receipt → invoice → matching → approval), technology/architecture section, footer links, "active in this demo" vs "optional / switched off" labels |
| 2 | Dashboard | KPI cards, volume and status charts, scenarios, activity, role actions | Date-range selector (needs API, §12.6), workspace indicator, quick-actions panel, activity as timeline |
| 3 | Suppliers | List, search, status filter, create, detail, edit, deactivate/reactivate, validation, pagination, states | Currency filter (needs a `currency` query parameter), `ConfirmDialog` |
| 4 | Purchase orders | List, filters, search, create/edit with line editor, issue, cancel, close, detail with receiving progress | Receiving history as timeline, `ConfirmDialog`, shared table |
| 5 | Goods receipts | List, receive form with ordered/received/remaining, validation, detail | Partial-receipt badges in the list, shared table |
| 6 | Invoices | List, filters, create/edit, detail tabs (Overview, Line items, Matching, Documents, History), documents, lifecycle actions | Separate **Exceptions** tab, rename History → **Audit trail** (timeline), breadcrumbs |
| 7 | AI extraction | Drop zone, samples, preview, field review with confidence, corrections, confirm, failure states, quota | Step indicator (uploading → reading → review); no fake percentage, because the server reads synchronously |
| 8 | Three-way matching | Overview page, per-invoice comparison, rule results, reason codes, explanations, run history | Summary cards via `StatCard`, shared table |
| 9 | Exceptions | List, status/reason filters, detail, notes, history, link to fix | Table layout, severity column (all are blocking today), guided "Fix the data → run matching again" panel, rematch shortcut to the invoice's Matching tab |
| 10 | Approvals | Queue with status filter, review page with evidence, approve, reject with reason, history | Queue as tabs (Pending/Approved/Rejected/All) with a table, reject-reason dialog, decision confirmation dialog, approver indicator |
| 11 | Audit history | Filterable list (entity, action, actor, dates), entity links | Table/timeline toggle, search box |
| 12 | Assistant | Page + panel, suggestions, loading, errors, sources, AI vs rules labelling | Remaining AI questions (needs API, §12.6) |
| 13 | **Reports & analytics** | — | Whole screen (needs API, §12.6) |
| 14 | Workspace settings | Identity, time left, seed version, reset (type-to-confirm), end demo | AI usage summary (needs API), demo limitations list, `ConfirmDialog` |

### 12.5 Navigation map

Sidebar under a "Workspace" heading (desktop; the drawer on phones shows the same): **Dashboard** and **Task list**
(with the number waiting for the current identity) at the top level; then the work areas as rows with their own icon
that open to show their pages, indented on a guide line: **Accounts Payable** — Suppliers, Purchase orders, Receipts,
Invoices, Document readings, Matching, Exceptions, Approvals · **Insight** — Reports, Assistant, Audit; **Settings**
last. Only accounts payable exists: no menu entry for areas the demo does not have. The current page is a tinted row with an
accent bar on its left edge; a closed group shows the total of the counts it hides; filtering by a group's name keeps
all its pages. The tablet icon rail separates the groups with a thin line. Every detail page has breadcrumbs back to
its list.

### 12.6 Conflicts with the brief and decisions needed

| # | Brief asks | Constraint | Proposal |
|---|---|---|---|
| D1 | Hero "AI-Powered Finance Operations" | AI is built but **switched off** in this demo (no key); CLAUDE.md: no AI-decided approvals, don't show unavailable features as real | Keep that headline only with a visible subline: "Deterministic matching and approvals. AI reads documents and answers questions — optional, switched off in this demo." Feature cards marked *Active* / *Optional* |
| D2 | Reports & analytics | No reporting API exists | **New read-only endpoint** `GET /api/v1/reports?from=&to=`: invoice totals per currency, status split, matching rate, exception rate by reason, supplier spend per currency, approval cycle time. Workspace-scoped, isolation-tested; no export |
| D3 | Dashboard date-range selector | Summary counts are current statuses, not period figures | Add `from`/`to` to the summary for **invoice-date-based** figures (volume, totals); status counts stay "now" and say so |
| D4 | AI usage and quota in assistant and settings | Only reading quota is exposed | **New read-only endpoint** `GET /api/v1/ai/usage`: this workspace's remaining readings, explanations and questions (no budget or cost data) |
| D5 | Workspace selector | One workspace per visitor by design | Indicator instead of a selector |
| D6 | Exception "resolution workflow" and severity | Exceptions clear only by correcting data and matching again; all current findings are blocking (business-workflows §4) | Guided fix-and-rematch panel; no manual resolve or waive button; severity shown as is |
| D7 | Upload and extraction progress | Reading is one synchronous request | Honest step indicator, no percentage |
| D8 | Approve/reject buttons | Already on the review page; maker-checker on the server | Add confirmation and reason dialogs; buttons shown disabled with the reason when the identity may not decide |

### 12.7 Responsive and accessibility rules

- **Phone (< 768 px):** drawer navigation, stacked cards, tables as labelled cards, full-width primary actions,
  44 px touch targets. **Tablet (768–1023 px):** sidebar collapses to an icon rail (labels as tooltips and accessible
  names), two-column card grids, wide tables scroll horizontally inside their card. **Desktop:** full sidebar,
  content up to 1280 px wide; at 1024 px every list table shows all its columns (secondary details such as the
  supplier or the order go on a second line in the cell; `e2e/layout.spec.ts`). The floating assistant button is a
  round icon on phones and has its label from `sm` up.
- **Navigation:** a new page opens at its top; Back and Forward return to where the visitor was, and filter or page
  changes in the address keep the place.
- WCAG 2.1 AA: text contrast ≥ 4.5:1, colour never the only signal, visible focus on every control, logical heading
  order, landmarks, one `h1` per page, skip link, page titles, dialogs with focus trap and focus return, live
  regions for toasts and async results, tables with captions and scoped headers, charts with text alternatives,
  `prefers-reduced-motion` respected. Checked by keyboard walk-through per screen; automated axe checks only if the
  dependency is approved.

### 12.8 Implementation roadmap (each slice: plan → build → tests → browser check desktop and phone → commit)

| Slice | Content | Backend |
|---|---|---|
| U1 ✅ | Tokens from §12.2, typography, `components/ui` (PageHeader, Breadcrumbs, StatCard, DataTable, SearchInput, FilterBar, Pagination, skeletons, ConfirmDialog, Toasts, Currency/DateDisplay, ActivityTimeline), collapsible sidebar, workspace indicator | — |
| U2 ✅ | Landing page (D1 wording, workflow visual, technology section, footer) | — |
| U3 ✅ | Dashboard (quick actions, timeline; date range if D3 approved) | D3 |
| U4 ✅ | Suppliers, purchase orders, receipts on the shared components; supplier currency filter | small `currency` filter |
| U5 ✅ | Invoices list and detail (Exceptions and Audit trail tabs) | — |
| U6 ✅ | Matching and exceptions (table, fix-and-rematch panel) | — |
| U7 ✅ | Approvals (tabs, dialogs, approver indicator) and audit (table/timeline) | — |
| U8 ✅ | AI extraction steps, assistant quota (D4) | D4 |
| U9 ✅ | Reports & analytics (D2), workspace settings (usage, limitations) | D2, D4 |
| U10 ✅ | Responsive and accessibility pass across all screens, Playwright updates | — |

**U1 as built:** tokens in `index.css`; `src/components/ui/` with `PageHeader`, `Breadcrumbs`, `StatCard`,
`DataTable`, `SearchInput`, `FilterBar`, `Pagination`, `Skeleton`/`TableSkeleton`/`CardSkeleton`, `ConfirmProvider` +
`useConfirm`, `ToastProvider` + `useToast`, `CurrencyDisplay`, `DateDisplay` (with `lib/dates.ts`) and
`ActivityTimeline`. All 10 `window.confirm` calls now use the confirmation dialog (focus on Cancel, Tab kept inside,
Escape cancels, page inert, focus returns); all 8 list pages use `Pagination`. The sidebar is grouped as in §12.5,
is an icon rail on tablets and can be collapsed on desktop (remembered per browser); the header shows the workspace
indicator. Pages adopt `PageHeader`, `DataTable`, `FilterBar`, toasts and the timeline in their own slices (U2–U9).

**U2 as built:** hero "AI-Powered Finance Operations" with the D1 note ("Rules and people decide; AI never
approves", AI only when enabled, every screen says which answered) and the CTA "Try Interactive Demo"; the workflow as
six ordered steps (purchase order → goods receipt → invoice → matching → approval → payment-ready); six features, each
marked "Rule-based · always on" or "Uses AI when enabled"; a "How it is built" section; an in-page link list before the
shared footer. No figures or claims beyond what the demo does.

**U3 as built:** `PageHeader`; status cards labelled "Status right now"; a period selector (4, 8, 13 or 26 weeks, in
the URL as `?period=`; 8 weeks sends no dates and uses the server default) that changes only the invoice-volume chart
and the new period figures (invoices dated in the period and their totals per currency); the status donut stays
current; a "Quick actions" panel per identity (approver: review approvals; clerk: new invoice, read a document, new
purchase order, fix exceptions; both: assistant, audit history), replacing the header buttons; recent activity as an
`ActivityTimeline` with colour by outcome. Backend: `from`/`to` on `/dashboard/summary` (api-design §3.2).

**U4 as built:** supplier, purchase order and goods receipt lists use `PageHeader` (main action as `PrimaryLink`),
`FilterBar` with `SearchInput`/`FilterSelect`/`FilterInput` (one "Clear filters" in the bar while a filter is set),
`DataTable`, `TableSkeleton` and `Pagination`; dates through `DateDisplay`, amounts through `CurrencyDisplay`. New
supplier currency filter (`?currency=`, backend `currency` parameter). Detail pages have breadcrumbs instead of
"← Back" links; successes (create, save, issue, deactivate, post receipt, …) are toasts, failures stay on the page. The
order's receipts are a "Receiving history" timeline. Not done: partial-receipt badges in the receipt list (a receipt
summary does not say whether its order is complete; the order's own status does).

**U5 as built:** the invoice list on `PageHeader`/`FilterBar`/`DataTable` (two actions: "Read from document" and
"New invoice"). Detail tabs are now Overview, Line items, Matching, **Exceptions** (new: every finding of this invoice,
open first, with severity, line, opened, notes and links to the exception; a note that open ones block submission and
clear only by correcting the data and matching again, with "Go to matching") and **Audit trail** (was History; a
timeline with field changes and a link to the filtered audit history; `?tab=history` still opens it). The open count
moved from the Matching tab to the Exceptions tab. Breadcrumbs; toasts after create, save and discard. `Tabs` now names
a counted tab as one phrase ("Exceptions, 1 open"); before, the computed name ran together ("Exceptions,1open").

**U6 as built:** the matching overview has `PageHeader`, `StatCard` figures with icons and the result table on
`DataTable` (filter buttons unchanged). The exception queue is a table (finding with its message, invoice and line,
severity, status, opened/resolved, notes) with `FilterBar` filters and one "Clear filters". The exception page has
breadcrumbs, a "How to clear it" panel for open exceptions (1. correct the data, link to the invoice; 2. run matching
again, link to the invoice's Matching tab; no close or waive button, D6), the timeline as `ActivityTimeline`, and a
toast after a note is added. Severity is shown as the data says: every current finding blocks submission.

**U7 as built:** the approval queue is in tabs (Pending with its count for every identity, Approved, Rejected,
All; `?status=`) with a table (invoice, supplier, amount, submitted, status, decision or what blocks the current
identity). The review page has breadcrumbs; Approve and Reject each ask in a confirmation dialog that names the invoice
and amount (D8); the reject reason stays in the page's text box, checked there (10–500 characters) and quoted in the
dialog, because the shared dialog has no input; success is a toast. For a clerk or an approver the request is not
assigned to, Approve and Reject are shown disabled and described by the reason; an own submission can still be tried
so the server's maker-checker refusal is visible. The audit page uses the shared filters and offers a Timeline (default)
or Table view (`?view=table`, kept when filters are cleared). Not done: a free-text search on the audit page, because
the audit API has no text filter.

**U8 as built:** `GET /api/v1/ai/usage` (D4, api-design §3.12). The assistant (page and panel) has one line under
the question box: with AI, the questions left of this workspace and that keyword rules answer after that; without AI,
that keyword rules answer every question without a limit; it is read again after each question. Document reading has
a four-step indicator (choose a document → read it → check the fields → confirm as a draft) on the start page (step 2
while the request runs) and on the reading (check, or all done once confirmed), with no percentage (D7), plus
breadcrumbs. The usage summary for workspace settings comes in U9.

**U9 as built:** `GET /api/v1/reports` (D2, api-design §3.13; the period rules now live in one `InvoicePeriod`
used by the dashboard too). `/app/reports` ("Reports" under Overview, every identity): the dashboard's period
selector (now `PeriodSelector`), totals per currency as cards, invoice status and matching results as labelled
horizontal bars (`Bars`: text first, bars decorative) with the matching rate of the invoices matching has judged,
exceptions by reason (raised, still open), approval time (decided, waiting, average, longest) and the amount invoiced
per supplier and currency (rejected left out). No export. Workspace settings gained "AI in this workspace" (from
`/ai/usage`) and "What this demo does not do".

**U10 as built:** `e2e/accessibility.spec.ts` visits every screen (23 pages and states, including every invoice tab
and the landing page) on desktop and at tablet width (820 px, sidebar as icon rail) and checks: exactly one visible
`h1`, a main landmark, no skipped heading levels, every link, button, field and tab named, images with alt text, unique
ids, no sideways scrolling. A keyboard-only test starts the demo with Tab and Enter, uses the skip link, checks that 25
consecutive focus stops all show a focus indicator, and answers a confirmation with Escape (focus starts on Cancel and
returns to the button). The phone test covers the reports page too. Contrast of the tokens was computed: text tokens
pass AA (ink 15.4:1, ink-muted 4.7:1 on page, white on brand-600 5.2:1, brand-700 links 6.9:1); two failures were fixed
(sidebar group labels slate-500 → slate-400, 3.6 → 6.7:1; landing hero eyebrow and footnote brand-100 → white, 4.2 →
5.2:1 or better). Not automated: a full contrast scan of every element and a screen reader pass (axe-core would need a
new dependency; not added).

E2E now runs against a production build served by `vite preview` (`dist-e2e`): the dev server sometimes stopped
silently under two test browsers on Windows; with the build, 5 of 5 full runs passed.

### 12.9 Redesign after the reference screenshot (R1–R4, 2026-11-28)

Your decisions: light **and** dark theme with a switch (system setting until chosen); the dashboard becomes a personal
work queue (charts to Reports); a grouped, collapsible sidebar with a menu filter; done before deployment. The
FinPilot AI name and logo stay; only the layout and style were taken from the reference.

- **R1 Themes:** `.dark` on `<html>` (Tailwind `@custom-variant dark`), set before the first paint by
  `public/theme-init.js` (a file: the CSP forbids inline scripts) and kept in sync by `lib/theme.ts`; a Sun/Moon
  button in the header before a demo, and System / Dark / Light in the profile menu inside one (System forgets the
  stored choice and follows the operating system again). Dark values for the tokens; the slate and status scales are reversed from Tailwind's own values
  (pale badges become dark with light text); a new `link` token for brand-coloured text; fixed colours for the sidebar,
  the dialog backdrop and three solid buttons (`danger-hover`, `warning-strong`).
- **R2 Sidebar:** group headers open and close (remembered; the current page's group stays open; the tablet rail keeps
  all icons), and a "Filter menu" box.
- **R3** `GET /api/v1/work-queue` (api-design §3.14).
- **R4 Dashboard "Your work":** what waits for the current identity today, with Refresh; four cards (to decide or
  finish, overdue, due in 7 days, with another person; amounts per currency); "Waiting for you" table by section
  (Procurement, Payables, Approvals) with count, oldest age and date, totals and one next-step link per kind of work;
  recent activity and the scenarios. The weekly volume chart moved to Reports (same period selector); the status donut
  and the dashboard's period selector were removed (Reports has both figures).

Every slice keeps all existing tests passing and adds tests for what it adds. No new dependencies are planned beyond the
two already approved.
