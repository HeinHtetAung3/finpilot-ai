# FinPilot AI — Implementation Progress

**Last verified:** 2026-11-26, against the repository after Phase 9 slice 5 (finance assistant). Status here is derived from the code, Git history and **test runs actually executed**; when this file
and the repository disagree, the repository wins.

Phase definitions: [development-roadmap.md](development-roadmap.md) (authoritative, Phase 1–11).

## Current position

| | |
|---|---|
| **Current phase** | Phase 11 (cloud deployment & portfolio launch) in progress: 11.1 image and production config written (local image build blocked by Docker Desktop), 11.2 CI workflow written, 11.3 Render Blueprint written. Nothing pushed or deployed. |
| **Next recommended task** | Get Docker Desktop starting (stale socket files in `%LOCALAPPDATA%\Docker\run`), build and smoke-test the image against a throw-away TLS PostgreSQL; then, with your approval, create the GitHub repository and push (CI runs), Neon + Render accounts, first deploy and live checks. Still awaiting approval: backend vulnerability scanner, Claude live test, `CLAUDE.md` milestone text, axe-core; Spring Boot 4.1.3 from 2026-12-03. |
| **Blocked on** | Nothing for Phase 10. The Claude live test needs your API key in `.env`. Not approved for installation (2026-11-26): JaCoCo, OWASP dependency-check, axe-core, so coverage figures, a backend vulnerability scan and automated accessibility checks are not part of Phase 10 unless you approve them later. |

## Phase status

| Phase | Status | Evidence |
|---|---|---|
| 1 — Project foundation | ✅ Complete | Commits `481679f`, `332531e`, `074e058`, `065c611`; tests below |
| 2 — System & business design | ✅ Approved (`101f209`); refresh for the master roadmap approved (`381111c`); relational database redesign approved 2026-11-16 (`45d828f`) | `docs/business-workflows.md`, `database-design.md`, `api-design.md`, `security-design.md`, `ui-design.md` |
| 3 — Demo auth, isolation & security | ✅ Complete (signed off) | See task table |
| 4 — Supplier management | ✅ Complete (signed off) | See Phase 4 table |
| 5 — Purchase orders & goods receipts | ✅ Complete (signed off) | See Phase 5 table |
| 6 — Invoice management | ✅ Complete (signed off) | See Phase 6 table |
| 7 — Matching & exceptions | ✅ Complete (signed off) | See Phase 7 table |
| 8 — Approvals & audit history | ✅ Complete (signed off) | See Phase 8 table |
| 9 — AI extraction & assistant | ✅ Complete (signed off; Claude live test carried over) | See Phase 9 table |
| 10 — Testing, security & polish | ✅ Complete (signed off) | See Phase 10 table |
| 11 — Deployment & portfolio | ⏳ In progress | See Phase 11 table |

### Phase 3 tasks

| Task | Status | Implementation | Commit |
|---|---|---|---|
| 3.1 Session/actor migrations | ✅ | `V2__demo_actors_and_sessions.sql`, `V3__audit_logs_sequences_idempotency.sql` | `9ee2ccb`, `57411f6` |
| 3.2 Demo session creation | ✅ | Opaque 256-bit token, SHA-256 hash only, HttpOnly SameSite=Strict cookie, idle 60 min / absolute 4 h, revocation, HMAC CSRF, demo-creation rate limit and global cap | `9ee2ccb` |
| 3.3 Workspace isolation | ✅ | Server-derived `DemoPrincipal`; workspace-scoped repositories (architecture test); strict JSON rejects `workspaceId`; 404 for foreign ids; composite workspace FKs | `9ee2ccb`, `57411f6`, `c9e867c` |
| 3.4 Demo actors and roles | ✅ | AP Clerk, Approver, Finance Manager (both roles); audited identity switching with token rotation; `@PreAuthorize` role checks | `9ee2ccb`, `57411f6` |
| 3.5 Demo seed data | ✅ | `WorkspaceSeeder` framework (`demo.seed`): ordered, versioned (`SEED_VERSION` 1 = identities), runs in the demo-start transaction, `WORKSPACE_SEEDED` audit event. Finance records are added by each module's seeder (Phase 4+) | this commit |
| 3.6 Workspace reset (+ expiry cleanup) | ✅ | `POST /api/v1/demo/workspace/reset` (atomic replacement, same identity slot, rotated tokens, confirmation word, 10/h per session); `WorkspaceCleanupService` + scheduled job (advisory lock, expire → revoke → delete after 1 h grace, 24 h idempotency-key retention); Workspace settings page with countdown and type-to-confirm reset | this commit |
| 3.7 Security tests | ✅ | Expired/invalid sessions, CSRF, Fetch Metadata, roles, cross-workspace (table-driven catalogue + schema rules), rate limits, reset isolation I-8 (3 catalogue attacks), reset rollback, cleanup scope | `9ee2ccb`, `57411f6`, `c9e867c`, this commit |

### Phase 4 tasks

| Task | Status | Implementation | Commit |
|---|---|---|---|
| 4.1 Database | ✅ | `V4__suppliers.sql`: workspace FK + composite `(workspace_id, id)`, unique code per workspace, composite actor FKs, CHECKs for code format, trimmed name, e-mail shape, currency, terms, status, deactivation consistency, version; list + FK indexes | this commit |
| 4.2 Backend | ✅ | `supplier` module (api/application/domain/persistence/seed): list (status, search, sort allow-list, paging), create (`409 DUPLICATE_SUPPLIER_CODE`, DB constraint as race backstop), get, update (version check → `409 VERSION_CONFLICT`, unchanged update not saved), deactivate/reactivate (`409 INVALID_STATE`), no DELETE; `@PreAuthorize(AP_CLERK)` on writes; one audit event per change with allow-listed diff; supplier seeder (seed v2) | this commit |
| 4.3 Frontend | ✅ | `/app/suppliers` list (search, status filter and page in the URL, loading/empty/error states, pagination), detail with deactivate/reactivate confirmation, create and edit forms (Zod rules mirroring the server, server field errors and duplicate code mapped onto fields, version-conflict message with reload), read-only notice for the Approver; TanStack Query cache cleared on every identity/workspace change | this commit |
| 4.4 Testing | ✅ | Backend: `SupplierIT` (13), `SupplierDomainTest` (5), `CommonWebRulesTest` (15), 7 supplier isolation attacks (`514e79d`). Frontend: `suppliers.test.tsx` (12) — list states, URL filters, approver read-only, cache refetch on identity switch, client and server validation, CSRF on writes, deactivate confirm, 404 page, version conflict | `514e79d`, this commit |

### Phase 5 tasks

| Task | Status | Implementation | Commit |
|---|---|---|---|
| 5.1 PO backend | ✅ | `V5__purchase_orders.sql` aligned with the approved design (composite keys, same-parent key for receipt/invoice lines, line-amount CHECK, `CLOSED` status with `closed_at`/`close_reason` CHECKs per D-D2); `purchaseorder` module: draft create/replace lines (version check), issue, cancel with reason, discard draft, list/detail with derived totals, `PO-000001` numbering, audit, PO seeder (seed v3), isolation attacks; shared `Money` and `PendingChanges` | this commit |
| 5.2 Seed versions | ✅ | `V6__demo_seed_versions.sql`: global catalogue (versions 1–3 back-filled), FK from `demo_workspaces.seed_version` added `NOT VALID` then validated; `SeedVersionCatalogIT` (4) checks the catalogue matches `SEED_VERSION`, unknown versions are rejected, in-use versions cannot be removed, FK validated | this commit |
| 5.3 PO screens | ✅ | `/app/purchase-orders` list (number search, status and supplier filters and page in the URL, server totals), detail (lines, derived total, issue/discard draft with confirmation, cancel with a 10–500 character reason, approver read-only, 404 page), create/edit draft form (line editor with add/remove, active suppliers only, supplier currency default, exact BigInt line-amount and total preview with HALF_UP, server field errors mapped to `lines.N.field`, version conflict with reload, issued orders not editable); shared `FormField`, `lib/decimal.ts`; nav and home links | this commit |
| 5.4 Goods receipts backend | ✅ | `V7__goods_receipts.sql` (same-parent composite FKs, immutable rows via `reject_update()` triggers, INCLUDE index for cumulative quantities, seed v4 catalogue row); `goodsreceipt` module: post under the PO row lock (`SELECT … FOR UPDATE`) with whole-receipt `422 OVER_RECEIPT` and per-line errors, `Idempotency-Key` required, received-date rule, PO status `PARTIALLY_RECEIVED`/`RECEIVED`, `GR-000001` numbering, `GOODS_RECEIVED` audit; receiving overview, list (PO and date filters) and detail; PO short close `POST /purchase-orders/{id}/close` (D-D2); `PurchaseOrderReceiving` contract (receipt module never uses PO persistence); seed v4 receipts; `ApiException.withErrors`; isolation catalogue +5 endpoints | this commit |
| 5.5 Receipt screens | ✅ | PO detail: per-line progress bars (ordered/received/open; "not delivered (closed)" after a short close), receipts of the order, Receive goods and Close order… (reason) actions; `/app/purchase-orders/:id/receive`: open quantity per line, live over-receipt check with exact decimals, "All" shortcut, one `Idempotency-Key` per form (kept for network retries, renewed after `IDEMPOTENCY_KEY_REUSED`), server `OVER_RECEIPT` errors mapped back to lines with a progress refresh; `/app/goods-receipts` list (date range in the URL) and detail; nav link; `apiClient` accepts extra headers | this commit |

### Phase 6 tasks

Scope agreed at the start of Phase 6: "manage its lifecycle" means the **draft** lifecycle (create, edit, discard,
documents); submit/approve/reject/revise/payment-ready need matching and approvals (Phases 7–8). Saving a draft
validates shape and workspace references only; inconsistencies are matching exceptions.

| Task | Status | Implementation | Commit |
|---|---|---|---|
| 6.1 Invoice backend | ✅ | `V8__invoices.sql` (invoices, invoice_items, invoice_documents metadata; partial unique index on accepted numbers; payment-ready, normalised-number and line-amount CHECKs; billed-quantity INCLUDE index; seed v5 row); `invoice` module: draft create/replace (version)/discard, `AP-000001` numbering, number normalisation (BD-13), stated totals kept as printed + server `linesTotal`, possible-duplicate warnings, list filters (status, match status, supplier, reference/number search), `GET /invoices/{id}/history` via new read-only `AuditTrail`; `PurchaseOrderDirectory` contract; seed v5 scenario drafts AP-000001..3; isolation catalogue +6 endpoints | this commit |
| 6.2 Invoice screens | ✅ | `/app/invoices` list (reference/number search, status, matching and supplier filters in the URL; workflow + matching badges); draft form (active suppliers, the supplier's billable POs only, PO-line picker that prefills description and price, currency defaults from supplier then PO, currency-mismatch hint, live "Totals check" preview of rule M9 that never blocks saving, server field errors on the right field, version conflict with reload); detail (lines with their PO line and "of another order" flag, computed lines total vs stated amounts, possible-duplicate warning with links, audit history with field changes, edit/discard for drafts); nav and home links | this commit |
| 6.3 Documents backend | ✅ | `DocumentStorage` interface + `LocalDiskDocumentStorage` (validated `<workspace>/<uuid>` keys, atomic writes, git-ignored `backend/var/documents`); `StorageTransactions` (delete on rollback, delete after commit); upload (multipart, drafts only, magic-byte type, ≤ 5 MB with clean 413, ≤ 3 per invoice under the invoice row lock, SHA-256 duplicate check, sanitised filename), download (attachment) and preview (inline, CSP sandbox, the only self-framable response), remove; documents on the invoice detail and in its history; removal with draft discard; `WorkspacesDeletedEvent` from cleanup → folder removed after commit; isolation catalogue +4 endpoints (victim owns a document) | this commit |
| 6.4 Documents screens | ✅ | Documents section on the invoice detail: list with type, size and upload time; preview (PDF in an iframe of the sandboxed `/preview` response, images inline, "open in a new tab"); download link to `/content`; upload for clerks on drafts (file picker with accepted types, client size hint, server verdicts mapped to clear messages, "synthetic files only" note, hidden at 3 documents); remove with confirmation; history labels; `apiPostForm` multipart support in the API client | this commit |

### Phase 7 tasks

Decisions taken at the start of Phase 7: line rules M5–M8 run only when a billable PO exists (otherwise only the
header cause is reported); short-closed (`CLOSED`) orders are billable; M6 takes precedence over M7; several invoice
lines billing one PO line are summed for M7; M9 is one finding; exceptions get the `assigned_to` column but no assign
endpoint yet.

| Task | Status | Implementation | Commit |
|---|---|---|---|
| 7.1 Matching engine | ✅ | `V9__matching.sql` (rule versions with v1 current at 0 % tolerance, immutable runs / line snapshots / ordered discrepancies, history kept when a draft line is removed); pure `MatchingEngine` (M1–M10, `compareTo` only, no DB/clock/AI); `MatchingService` locks PO → invoice, reads receipts and quantity billed on other submitted invoices, stores the run, sets `match_status`, audits `INVOICE_MATCHED`; `POST /invoices/{id}/match`, run history, run detail; WF-24 receipts mark matched drafts `OUTDATED` (event); contracts `PurchaseOrderMatching`, `GoodsReceiptDirectory`, `InvoiceMatching`, `ActorDirectory`; isolation +3 endpoints | this commit |
| 7.2 Exceptions backend | ✅ | `V10__exceptions.sql` (one OPEN per invoice/code/line via partial unique index `NULLS NOT DISTINCT`, resolution consistency CHECK, append-only events, latest explanation on the exception); `ExceptionReconciler` called by every run: open new issues (with recurrence link), refresh still-found ones, resolve the rest as `DATA_CORRECTED`; `GET /exceptions` queue (status/code/invoice filters), detail with timeline and run numbers, `POST /exceptions/{id}/notes` (audited without the text); no resolve endpoint; seed v6 runs matching on AP-000001..3 (two open exceptions in every new demo); isolation +3 endpoints | this commit |
| 7.3 Matching screens | ✅ | "Three-way matching" section on the invoice detail: Run matching (clerks, drafts; 409 explained), result banner (run, rules version, tolerance, checked by; exceptions opened/resolved by this run), findings with plain-language title, rule, line references, expected vs found and next step, per-line comparison invoiced / ordered / received / billed elsewhere / available / prices with the cells of each finding highlighted, outdated hint, the invoice's open and resolved exceptions, run history with earlier runs viewable; history label for matching runs | this commit |
| 7.4 Exception screens | ✅ | `/app/exceptions` work queue (open by default, status and reason filters in the URL, explanation, invoice link, note count, empty state); `/app/exceptions/:id` (what matching found, expected vs found, next step, opened / last found / resolved runs, recurrence link, timeline, "Add an investigation note" for clerks, no resolve button); links from the invoice's exception list; nav and home links | this commit |

### Phase 8 tasks

Decisions taken at the start of Phase 8: a blocked submission commits its SUBMIT run and answers 422 with the result;
an assigned approver (optional) restricts who may decide; revise marks the match `OUTDATED`; a draft with revision > 1
cannot be discarded; approval history is read through `GET /approval-requests?invoiceId=` so the invoice module does
not depend on approvals; decision text stays on the decision, the audit records its length.

| Task | Status | Implementation | Commit |
|---|---|---|---|
| 8.1 Approvals backend | ✅ | `V11__approvals.sql` (one pending request per invoice, one request per revision, one immutable decision per request, maker-checker by composite FK + CHECK); `approval` module on the contracts `InvoiceWorkflow` and `MatchingService.execute`; submit (SUBMIT run under PO → invoice locks, evidence), queue, detail, approve, reject; revise and payment-ready on the invoice; seed v7; isolation +7 endpoints | `c8238d4`, `a1e082b` |
| 8.2 Approval screens | ✅ | `/app/approvals` queue (pending by default, status filter in the URL, who may decide per identity) with a pending badge in the navigation for approvers; `/app/approvals/:id` (invoice summary, note when the invoice was revised since, decision form, evidence run); "Approval" section on the invoice (submit with optional approver, blocked submission explained and its run shown, approval history, revise, payment-ready after confirmation); discard hidden for resubmittable drafts; own submissions keep the form so the server's maker-checker refusal can be seen (ui-design §5). The audit of a blocked submission no longer lists an unchanged match status | this commit |
| 8.3 Audit history API and screen | ✅ | `GET /audit-events` (newest first; filters record, action, identity, time range; fixed SQL fragments with bound values, workspace condition first; no ids of workspaces or sessions); `/app/audit` with filters in the URL, whole local days, links to records that still exist, roles at the time of the event; `AuditCompletenessIT` calls every state-changing endpoint and fails when one writes no event or is not exercised; isolation +1 endpoint | this commit |

### Phase 9 tasks

Decisions: extraction is **upload first** (approved 2026-11-25; the design docs disagreed); readings are synchronous with a
20 s limit instead of `202` + polling; the demo reader returns fixed results for two bundled synthetic PDFs only and is
labelled as not AI; quota and worst-case cost are reserved under an advisory lock before each call; a timed-out call keeps
its reservation because it may still be billed; no database transaction is open during a provider call.

| Task | Status | Implementation | Commit |
|---|---|---|---|
| 9.1 Extraction backend | ✅ | `V12__ai_extraction.sql`; `ai` module: `ExtractionProvider` (BD-19) with `DemoExtractionProvider`, strict `ExtractionSchema` v1, `AiUsage` quotas and daily budget, `ExtractionService` (reserve → call → record; confirm → draft through `InvoiceService`, discard), per-field review by comparison, sandboxed preview; samples from `scripts/generate_ai_samples.py`; isolation +8 endpoints | `2f67ffb` |
| 9.2 Extraction screens | ✅ | `/app/extractions` (samples, upload, quota, unavailable and refused states, readings); `/app/extractions/:id` (document beside the invoice form filled with what was read, notes per field, Confirm disabled until every low/unknown value is ticked, discard, results after review, read-only for approvers); exact-match linking of supplier, order and lines; demo reader labelled as not AI; source on the invoice, audit labels and links; shared `DocumentPreview` (PDF without sidebar, fitted to width) and upload rules; Prettier `endOfLine: auto` (Windows checkouts are CRLF) | this commit |
| 9.3 Claude reader | ✅ built, live test open | Chosen: Claude Haiku 5.5 (`docs/ai-provider-comparison.md`); `ClaudeExtractionProvider` with the official SDK (`anthropic-java` 3.8.0, approved): document measured before the paid call (max 40,000 tokens in, 8,000 out, so USD 0.008 worst case), no retries, no logging, fixed service URL, own schema without union types; `ConsistencyChecks` lower confidence on contradictions and unknown records; 90-day cleanup of `ai_usage_records`; `ClaudeLiveEvaluation` (manual, opt-in). Also `V13__audit_sequence.sql`: audit events of one clock tick were ordered by random id | this commit |
| 9.4 Discrepancy explanations | ✅ | `POST /matching-results/{id}/explanation` for every identity. `ExplanationWriter`: fixed sentences plus derived arithmetic (excess quantity, price difference, percent and effect on the line, total difference), always available. Optional `ClaudeExplanationProvider` (off by default) gets only that finished explanation and may reword it; `ExplanationGrounding` accepts the wording only if each item keeps to its own numbers, with no number words, markup, links, control characters or advice to approve, waive, pay or delete; otherwise the fixed wording is shown (still 200, with the reason). Shared `ClaudeMessages` (one bounded call) and `AiCalls` (time limit, parallel cap); `AiUsage` quotas per operation, shared daily budget. Audited, read-only (finance tables unchanged in the test). "Explain this result" panel under the discrepancies, labelled fixed wording or AI | this commit |
| 9.5 Finance assistant | ✅ | `POST /assistant/questions` for every identity: understand, then answer by code. `QuestionRules` (keywords, references normalised, requests to act or judge declined first) or optional `ClaudeQuestionProvider` (off by default; sees only the question, returns one of 8 types and a reference, validated; failures fall back to the rules). `AssistantAnswers` uses the scoped read services of invoices, exceptions, purchase orders and suppliers; totals per currency; sources as links. Not stored (D-L1); audited with length and type only. `/app/assistant` page with example questions, 500-character limit, sources, how the question was understood, cleared on leaving. The slide-over panel of ui-design §10 is left for Phase 10 | this commit |

### Phase 10 tasks

Planned slices (approved 2026-11-26): 1 end-to-end tests, 2 security review, 3 backend test review, 4 UI polish and
accessibility, 5 demo reliability and observability. Installs approved: Playwright only (`@playwright/test` 1.65.0,
pinned; the newer 1.65.1 was under two weeks old).

| Task | Status | Implementation | Commit |
|---|---|---|---|
| 10.1 End-to-end tests | ✅ | `frontend/e2e` with Playwright (Chromium): full AP flow incl. explanation, receipt, re-match, maker-checker approval and payment-ready; approver/clerk split; reset; two isolated visitors; assistant; phone-size check of all main pages. Own backend (8082, `finpilot_test`) and Vite (5174) started by Playwright; `tsconfig.e2e.json`; Vitest ignores `e2e/`. **Defect found and fixed:** posting a goods receipt did not refresh invoices, so an invoice kept showing its old "Exception" result for up to 30 s after the server had marked it outdated (WF-24); regression test in `goodsReceipts.test.tsx` | `08a61c3` |
| 10.2 Security review | ✅ | Report: `docs/security-review.md`. Configuration review, live probes against a separate backend on `finpilot_test`, Git-history and dependency checks. Fixed: **S-1** (medium) request bodies had no size limit, a 50 MB JSON body was parsed in full → `RequestSizeLimitFilter` (256 kB, also for chunked bodies, before security); **S-2** missing defensive headers on API responses → CSP, `Referrer-Policy`, `Permissions-Policy`, COOP, CORP (previews keep their sandbox CSP); **S-3** two error messages described internals or echoed input. `SecurityHardeningIT` 6; confirmed that the size tests fail with the filter disabled. Open, need your approval: Spring Boot patch upgrade after 2026-12-03, `npm audit fix` for the lint tooling, a backend vulnerability scanner | `619dcdd` |
| 10.3 Backend test review | ✅ | Reviewed by area (rules, validation, constraints, transitions, authorization, isolation, concurrency) instead of by coverage figures (JaCoCo not approved). Gaps closed: **authorization completeness** — `AuditCompletenessIT` now sends every role-restricted request as the identity that must not do it first (403 `FORBIDDEN_ROLE`, nothing written) and fails for any state-changing endpoint without a documented role (25 clerk, 2 approver, 6 any identity); confirmed it fails when one `@PreAuthorize` is removed. **Invoice lifecycle** — `InvoiceLifecycleTest`: every transition from every status (35 pairs), refusals leave the invoice unchanged, only a matched draft is submitted, payment-ready is final. **Database constraints** — `FinanceConstraintsIT`: 22 finance CHECK constraints and the database maker-checker rule triggered by direct SQL, rows unchanged (before: 16 of 120 constraints exercised, now 38). **Concurrency** — eight simultaneous saves of one draft from the same version: one wins, seven get `VERSION_CONFLICT`. Already well covered and left as is: isolation (catalogue of every endpoint), decisions, submissions, receipts, matching, numbering, AI quotas | `5bdd027` |
| 10.4 UI polish & accessibility | ✅ | **Dashboard** (ui-design §4, BR-12): `GET /api/v1/dashboard/summary` (aggregate SQL scoped by workspace, totals per currency, 8 newest audit events; `DashboardIT` 5) and the `/app` page: figure cards linking to their lists, role-aware actions, a "Try these scenarios" checklist whose done states are read from the data, recent activity (`97d7010`). **Navigation** (ui-design §3): sidebar on wide screens, drawer behind a Menu button on phones (closes on navigation and Escape), badges for open exceptions and pending approvals with the counts in the link names, "Document readings" added. **Phone tables**: the four list tables become labelled cards below 640 px (`stack-table`, `data-label`). **Assistant panel** on every workspace page (dialog, focus into the question box and back to its button, conversation kept until reload; shared `AssistantChat`). **Code splitting**: per-feature route chunks with React Router `lazy`; main bundle 691 kB → 250 kB (196 → 78 kB gzip), no size warning. **Accessibility pass** (manual; axe not approved): keyboard focus visible everywhere, landmarks and one h1 per page, no unnamed controls or images without alt; added a skip link and a browser title per page (WCAG 2.4.2). Found and fixed: closing the panel lost keyboard focus. Not done: the identity colour badge of ui-design §3 and a screen-reader run with a real reader | `97d7010`, `71496ed` |
| 10.7 UI redesign (your mockup) | ✅ | Following the mockup you supplied, real data only (no invented trends, notifications, bulk actions or Reports page; decisions stay on the review page). Approved additions: `lucide-react` 1.72.0 and `@fontsource-variable/inter` 5.3.0 (pinned, older than two weeks). Violet brand tokens and Inter; navy sidebar with icons, the brand and a new Matching entry; KPI cards with icon tiles; SVG bar chart of weekly invoice volume (new `invoiceVolume` in `/dashboard/summary`, `DashboardIT`) and status donut, both with text alternatives; card and table restyle with search icons; invoice detail in accessible tabs (Overview, Line items, Matching, Documents, History; tab in the URL); new `/app/matching` overview; violet landing hero; document drop zone; assistant icons. Tests and E2E updated to the tabs. Not done from the mockup: tables for the exception and approval queues (they keep their card lists), tabs on the approval queue | `1941690`…`2a1f4ff` |
| 10.8 Premium UI specification | ✅ approved | Audit of the frontend against the premium UI brief, design tokens, component inventory, screen gaps, navigation map, responsive and accessibility rules, conflicts D1–D8 and roadmap U1–U10 in `ui-design.md` §12. Awaiting approval; no UI code changed | — |
| 10.9 UI slice U1: tokens and shared components | ✅ | Brief's colour tokens; 13 shared components in `components/ui` with tests; confirmation dialog replaces all `window.confirm` (unit tests and E2E answer it); one `Pagination` for 8 lists; grouped sidebar, tablet icon rail, collapsible on desktop; workspace indicator. No new dependencies, no backend change | — |
| 10.10 UI slice U2: landing page | ✅ | Headline with the D1 wording (AI never approves, optional and labelled), CTA "Try Interactive Demo", six-step workflow, features marked rule-based or AI-when-enabled, technology section, in-page links; landing tests; unit and E2E tests use the new CTA name | — |
| 10.11 UI slice U3: dashboard with period (D3) | ✅ | `from`/`to` on `/dashboard/summary` (validated, max 366 days, workspace-scoped): `period` figures and weekly volume follow invoice dates, status counts stay current; 4 new `DashboardIT` tests (default period, in-period only, edge weeks, invalid periods). Dashboard: period selector in the URL, period figures, quick actions per identity, activity timeline; period date tests | — |
| 10.12 UI slice U4: suppliers, purchase orders, receipts | ✅ | Supplier `currency` filter (repository, service, controller; `SupplierIT` cases incl. invalid codes). Lists on `PageHeader`/`FilterBar`/`DataTable`; new `FilterSelect`, `FilterInput`, `FilterSubmit`, `PrimaryLink`; breadcrumbs and toasts on detail and form pages; receiving history as a timeline; dates and amounts through the shared displays | — |
| 10.13 UI slice U5: invoices | ✅ | Invoice list on shared components; detail with breadcrumbs, new Exceptions tab (table, guidance, link to matching), Audit trail tab as a timeline (old `?tab=history` links kept), toasts after create/save/discard; `Tabs` accessible-name fix for counts. No backend change | — |
| 10.14 UI slice U6: matching and exceptions | ✅ | Matching overview on `StatCard`/`DataTable`; exception queue as a table with shared filters; exception detail with breadcrumbs, a fix-and-rematch panel (links only, no manual resolution), timeline and note toast. No backend change | — |
| 10.15 UI slice U7: approvals and audit | ✅ | Approval queue in tabs with a table; decisions confirmed in dialogs (amount named, reject reason quoted) with toasts; decision buttons disabled with the reason when the identity cannot decide; audit page with shared filters and timeline/table views; `Tabs` `countLabel`. No backend change; no audit text search (no API) | — |
| 10.16 UI slice U8: AI usage and reading steps | ✅ | `GET /api/v1/ai/usage` (`AiUsageView`, `AiUsageController`, `AiUsage.remaining`/`workspaceLimit`; `AiUsageIT`: modes and counts, own workspace only, every identity, session required). Restored the workspace condition in `AiUsage.usedByWorkspace` that an uncommitted edit from another session had removed. Assistant usage line; reading step indicator; breadcrumbs on reading pages | — |
| 10.17 UI slice U9: reports and settings | ✅ | `GET /api/v1/reports` (`ReportService`, `ReportController`, shared `InvoicePeriod`; `ReportIT` 4 tests; isolation catalogue entry). Reports page with period, per-currency totals, status and matching bars, exceptions by reason, approval time, supplier totals; nav entry "Reports". Settings: AI usage summary and demo limitations | — |
| 10.18 UI slice U10: responsive and accessibility pass | ✅ | Structural accessibility check of every screen on desktop and tablet, keyboard-only walk with visible focus, reports on the phone test; two contrast fixes; E2E against a production build (`vite preview`), which ended the intermittent server stops (5/5 full runs). No new dependencies | — |
| 10.19 Redesign R1–R4 (reference screenshot) | ✅ | Light and dark themes with a switch; collapsible sidebar groups with a menu filter; `GET /api/v1/work-queue` (`WorkQueueService`, `WorkQueueIT` 5 tests, isolation entry; a clerk-without-approver bug found by the test and fixed); dashboard rebuilt as "Your work"; weekly volume chart moved to Reports. Phase 11 paused for this (backend part 11.1 committed, image build waiting for Docker Desktop) | — |
| 10.20 Dependency security updates | ✅ | Approved 2026-11-30. `npm audit`: 7 moderate findings, all lint tooling (minimatch under `typescript-eslint` 8.72.2; nothing shipped to the browser) → `typescript-eslint` 8.73.0 (released 2026-11-16) instead of `npm audit fix`, which would have taken 8.74.0 (7 days old); its new dependency `ignore` kept at 7.0.14 because 7.0.17 was 5 days old; audit now 0. Spring Boot 4.1.3 (released 2026-11-19) held until 2026-12-03 under the two-week rule | — |
| 10.21 Run-through and 320 px fix | ✅ | Manual run on `finpilot_dev` (2026-11-30): demo start, "Your work" figures, AP-000001 submitted (Matched) → approved by Sam → payment-ready by Jordan, Morgan refused on own AP-000005 (maker-checker), audit trail, reports, exceptions. Found: below 375 px the "Acting as" picker could not shrink and the page scrolled sideways (25 px at 320 px) → header row and picker may shrink. New E2E test: every main page at 320 px (WCAG reflow width); fails without the fix, passes with it | — |
| 10.22 Sidebar layout | ✅ | On request (reference screenshot, own branding kept): top-level links plus groups as rows with their own icon that open to show indented pages; accent bar on the current page; a closed group shows the total of its counts; filtering by a group's name keeps its pages; sidebar 272 px. `AppLayout.test.tsx` +1 test (proved by removing the total). 243 unit, 14 E2E | `f9360e4` |
| 10.23 Task list and Accounts Payable menu | ✅ | On request: menu is Dashboard, **Task list** (count waiting), **Accounts Payable** (all AP pages), Insight (Reports, Assistant, Audit), Settings; no entries for areas the demo does not have (receivables, bank, ledger stay out of scope). `GET /api/v1/work-queue/tasks` (`WorkTaskService`, conditions shared with `WorkQueueService`; `WorkQueueIT` +4 tests, proved by removing the workspace condition; isolation catalogue entry). `/app/tasks` page: search, action and overdue filters in the address, links to each record (`taskList.test.tsx` 4 tests, proved by breaking the links). Any successful change marks the queue for re-reading | this commit |
| 10.24 UI fixes from a run-through | ✅ | On request (2026-12-01): (1) pages open at their top (`ScrollToTop` in `AppLayout`; not on Back/Forward); (2) at 1024 px every list table fits: smaller cell padding, supplier under the record on the Task list, PO under the reference on Invoices, amount and due date together; one wrapper per cell so two-line cells stay together in phone cards; (3) landing button text a fixed dark purple (was the pale dark-theme link colour on white); (4) the hero invoice card uses fixed colours (the dark theme reverses slate and green) and the tick moved off the "Matched" row; (5) the assistant button is a round icon on phones. Tests: `AppLayout.test.tsx` +1 (proved by removing `ScrollToTop`), new `e2e/layout.spec.ts` 2 tests (proved by widening a column: "197px of the table are hidden"). 248 unit, 16 E2E | this commit |
| 10.25 Profile menu | ✅ | On request (2026-12-01, reference screenshot, own branding kept): the header's "Acting as" select and theme button became one profile menu (`ProfileMenu`): initials in the identity colour (name and title from `sm` up), and a panel with identity and time left, **Act as** (radio choices, same confirmation and server-side switch), **Appearance** System / Dark / Light (`lib/theme.ts` now stores a choice; System removes it), Workspace settings, System status and **End demo** (shared `useEndDemo` with the banner and settings page). Closes on Escape (focus returns), click outside or a page change; on phones the header group is right-aligned so the panel fits 375 px. Tests: 252 unit (new: menu cancel/escape/links/end demo, appearance three-way and system follow) and 16 E2E; two broken guards caught (System not forgetting the choice; focus not returned). The E2E `Approve` selector is now exact: "Acting as Sam Rivera, Approver" matched it. |
| 10.26 Reports as tables | ✅ | On request (2026-12-01, "without chart styles"): `/app/reports` shows every part as a table (`DataTable`, `ReportSection`): totals per currency (currency, invoices, amount; replaces the cards), invoice status and three-way matching (count and share of the total, in whole percent), exceptions by reason (raised, still open, resolved), approval time (measure and value), invoices per week (`VolumeTable`, half width) and the supplier table as before. Same API and figures; `Bars`, `VolumeChart` and the unused dashboard `charts.tsx` removed. Tests: Reports unit tests read the table rows (a wrong share total was caught on purpose); E2E checks the week and currency rows. |
| 10.27 Reports given hierarchy | ✅ | On request (2026-12-01, after a review of the table version), still no charts: four headline figures first (invoices, % matched of judged, open exceptions of raised, average approval time; counts only, no amount added across currencies); status and matching rows as labelled `StatusBadge` pills; bold totals rows (`DataTable` `footer`, a `tfoot` that also stacks on phones) under status, matching and exceptions (none for currency or supplier tables: currencies are never added); invoices per week as a wrapping strip of week tiles (`WeeklyVolume`, each tile named "Week of … : n invoices"); the period picker as an outlined segmented control (compact under `sm` so 320 px fits). Tests: unit tests check the headline, totals rows, pills and week tiles (two broken totals caught on purpose); 16 E2E, including the 320 px reflow check that caught the first, too-wide picker. |
| 10.6 Completion before deployment | ✅ | On your request, the visible gaps closed before Phase 11: **seed v8** (`V14`, `SEED_VERSION` 8) adds PO-000006 with a full receipt, AP-000006 approved and payment-ready, and AP-000007 rejected with a reason, through new seed paths that use the same entity rules (`ApprovalService.decideForSeed`, `InvoiceWorkflow.markPaymentReadyForSeed`); **footer** text replaced ("Phase 1: foundation"); **identity colour** next to "Acting as" (clerk teal, approver violet, both amber, with the title as text); **confirmation before switching identity** that says what changes; checklist scenario "Revise a rejected invoice". Tests updated for the new seed (numbering, lists, dashboard); E2E figures made exact. Found and fixed: the E2E backend used the real cap of 300 active workspaces while `finpilot_test` keeps earlier test runs' workspaces; an expiry test that could pass or fail depending on whether the page's data was cached. Not done: real AI (needs your key), a screen-reader test, `CLAUDE.md` text | `03d7370` |
| 10.5 Demo reliability & observability | ✅ | **Orphan file sweep** (open item since Phase 6): `OrphanDocumentSweep` runs after every cleanup and deletes stored files whose workspace is gone or that no module claims (`DocumentReferences` per module: invoice documents, extraction documents); files changed within the last hour are never touched (uploads write before their commit); `DocumentStorage.list()`. **Expired demo on any page**: any request answered with 401 returns the visitor to the start page with "Your demo session has ended" (before: error boxes inside a workspace that was gone; only session actions handled it). **Request log**: one line per API request with method, route pattern, status and duration, tagged with the request id; no ids or query strings, no health probes. **Readiness**: `documentStorage` health indicator (writes and deletes a probe file); readiness group = `readinessState,db,documentStorage`. Tests: `OrphanDocumentSweepIT` 2, `ObservabilityIT` 2, `DocumentStorageHealthIndicatorTest` 3, two session tests, an E2E test that removes the session cookie mid-use. Found and fixed: my first sweep would have removed recent files of a deleted workspace (caught while writing it; covered by a test); a flaky title test (read the title before its effect ran) | `ffb3e4b` |

Shared pieces added for every later module: `PageResponse` / `PageRequests` (paging envelope, sort allow-list),
`CurrencyCode`, `@ExampleDomainEmail`.

Also delivered in Phase 3 (from the security design): append-only audit trail written in the business transaction,
per-workspace document numbering, idempotency keys, RFC 9457 errors with `code` + `requestId`, request-id
correlation in logs and audit, per-session mutation rate limit.

### Phase 11 tasks

| Task | Status | Evidence | Commit |
|---|---|---|---|
| 11.1 One image, production profile | ⏳ image not built locally | `SinglePageAppConfig` (app and API on one origin), `application-prod.yml`, `ClientAddresses`, `ProductionSafetyCheck`; multi-stage `Dockerfile` (non-root JRE, health check). **Found 2026-11-30 and fixed:** the safety check ran after Flyway had connected, so an unencrypted URL would have sent the password before the refusal; now a `BeanFactoryPostProcessor`, guarded by `ProductionStartupTest` (fails on the old version with "Connection to 127.0.0.1:1 refused"). Local `docker build` blocked: Docker Desktop crashes on start (stale socket files it cannot remove) | backend part earlier; this commit |
| 11.2 CI | ✅ written, not yet run | `.github/workflows/ci.yml`: backend `verify` on PostgreSQL 18.6, frontend checks + `npm audit --audit-level=high`, Playwright, image build + refusal check; actions pinned to SHAs, read-only permissions; `backend/mvnw` made executable. Runs on the first push | this commit |
| 11.3 Render Blueprint | ⏳ written | `render.yaml` (Docker, free, Singapore, readiness health check, deploy after checks pass, generated CSRF key, database values asked once). Accounts, push and deploy need you | this commit |
| 11.4 Portfolio material | ⏳ not started | — | — |

## Verified tests (last run 2026-11-25 on Windows, local PostgreSQL 18.7)

| Suite | Command | Result |
|---|---|---|
| Backend unit + web slice | `mvnw verify` (Surefire) | **312 passed**, 0 failed (after Phase 10 slice 5, `DocumentStorageHealthIndicatorTest` 3; `InvoiceLifecycleTest` 8; earlier, after the dashboard: 301; Phase 9 slice 5 added `QuestionRulesTest` and `ClaudeQuestionProviderTest`; earlier counts incl. `ExplanationGroundingTest` 44, `ExplanationWriterTest` 20, `ClaudeExplanationProviderTest` 11, `ClaudeExtractionProviderTest` 28) |
| Backend PostgreSQL integration | `mvnw verify` (Failsafe, `finpilot_test`) | **368 passed**, 0 failed (after Phase 10 slice 5: `OrphanDocumentSweepIT` 2, `ObservabilityIT` 2; test review: `FinanceConstraintsIT` 23, `InvoiceIT` +1 concurrent saves, `AuditCompletenessIT` now also checks roles; earlier: `SecurityHardeningIT` 6; `DashboardIT` 5; Phase 9 slice 5 added `AssistantIT` 11 and `AssistantProviderIT` 13; earlier counts incl. `ExplanationIT` 13, `ExtractionIT` 19, `ExtractionProviderIT` 8, isolation +1 endpoint) |
| Assistant acceptance (Phase 9 slice 5) | `AssistantIT`, `AssistantProviderIT`, `QuestionRulesTest` | Seeded answers with sources; declined actions and advice; finance tables unchanged and question text not stored; another workspace invisible, also by supplier name; validation and CSRF; invalid AI choices, outage, crash, time limit and quota fall back to the rules; no connection held during the call |
| Explanation acceptance (Phase 9 slice 4) | `ExplanationIT`, `ExplanationGroundingTest`; temporary code breaks | Invented numbers and advice, outage, crash, empty answer, time limit, quota in parallel, own quota but shared budget, no connection held, finance tables unchanged, 404 for other workspaces. Confirmed that tests fail when the grounding check is skipped and when the quotas ignore the operation |
| Extraction acceptance (Phase 9 slice 1) | `ExtractionIT`, `ExtractionProviderIT`; temporary code breaks | Timeout, refusal, truncation, outage, hostile output; quota and budget under parallel use; one winner for confirm/discard; confirmed that tests fail without the quota lock, without the review lock, and with a connection held during the call |
| Approval acceptance (Phase 8 slice 1) | `ApprovalIT`; temporary code breaks | Maker-checker in service and database, blocked submissions, routing, roles, reject → revise → resubmit, payment-ready, four races. Confirmed that tests fail without the self-approval check, without the invoice/request locks and without the PO lock |
| Supplier acceptance (Phase 4 slice 1) | `SupplierIT`, isolation catalogue | CRUD, per-workspace uniqueness, optimistic locking, audit diffs, validation field errors, filter/search/sort/paging, approver read-only, manager allowed, no hard delete; B cannot read/update/(de)activate A's suppliers |
| Reset & cleanup acceptance (3.6) | `WorkspaceResetIT`, `WorkspaceResetFailureIT`, `WorkspaceCleanupIT`, isolation catalogue | fresh workspace + same identity + rotated tokens; old ids 404; no extension of expiry; failure leaves everything unchanged; only due workspaces expired/deleted; overlapping run skips |
| Seed acceptance (3.5) | `WorkspaceSeedIT`, `WorkspaceSeedFailureIT` | deterministic content across workspaces; failure rolls back everything; median seed **5 ms** (budget 300 ms); no non-example e-mail domains |
| End-to-end (Phase 10 slice 1) | `npm run e2e` (Playwright, Chromium, own backend on `finpilot_test`) | **8 passed** (6 desktop, 2 phone; after slice 5; `--repeat-each=2`: 16 passed); earlier: 7 after the UI slice, with the dev servers running at the same time; earlier repeated run `--repeat-each=2`: **12 passed**, none flaky |
| Frontend unit/component | `npm test` | **190 passed** (19 files; after slice 5, two session-expiry tests; after the UI slice: navigation, drawer, assistant panel, skip link and titles; `dashboard.test.tsx` 8; earlier: after Phase 10 slice 1; earlier: after Phase 9 slice 4, `matching.test.tsx` +9 for explanations; earlier: after Phase 9 slice 2; incl. `extractions.test.tsx` 18, `approvals.test.tsx` 17, `audit.test.tsx` 6). One matching test timed out once under load before `asyncUtilTimeout` was raised to 3 s; later full runs passed |
| Frontend static checks | `npm run typecheck`, `lint`, `format:check`, `build` | all OK |
| Dependency audit (frontend runtime) | `npm audit --omit=dev` | 0 vulnerabilities (after adding TanStack Query 5.107, React Hook Form 7.92, Zod 4.6, @hookform/resolvers 7.0) |
| Runtime (5, slice 3) | Browser against `finpilot_dev` via Vite | List shows 5 seeded POs with server totals; form lists only active suppliers; preview 3 × 0.1 = €0.30; saved as PO-000006 with server amount €0.30; 375 px: no page overflow on list and form; clean console after fresh load. Issue/cancel not clicked in the browser (native confirm dialog) — covered by component and backend tests |
| Runtime (5, slice 5) | Browser against `finpilot_dev` via Vite | Issued PO-000002 (seed-v3 workspace): 12 flagged live ("Only 10 EA are still open"); 6 posted → GR-000001 detail; PO → Partially received, "6 of 10 EA received · 4 open", actions Receive/Close; short close with reason → Closed, receive action gone, "4 not delivered (closed)"; 375 px: no page overflow on PO detail and receipts list |
| Runtime (6, slice 2) | Browser against `finpilot_dev` via Vite | Seeded AP-000001..3 listed; AP-000003 detail "✓ The stated amounts add up"; new invoice: Bluepeak → POs 4/3 offered, PO-000004 → USD, PO line pick prefilled "On-site IT support" at 95.00, qty 8 → "Lines add up to $760.00"; total 821.80 → "Subtotal + tax is $820.80, but the stated total differs"; saved as AP-000004 with possible duplicate AP-000001 and history "Created by Jordan Lee"; 375 px: no page overflow on list, detail, edit |
| Runtime (6, slice 3) | curl via Vite proxy against `finpilot_dev` | PDF upload 201; HTML named `.pdf` → 415 `UNSUPPORTED_FILE_TYPE`; download bytes identical with `attachment`, `nosniff`, `no-store`, CSP `sandbox`, `X-Frame-Options: DENY`; preview `inline` + `SAMEORIGIN`; file under git-ignored `backend/var/documents` (the Windows curl sent the filename in the console code page, so "März" arrived as U+FFFD; browsers send UTF-8, covered by `InvoiceDocumentIT`) |
| Runtime (6, slice 4) | Browser against `finpilot_dev` via Vite | Synthetic PDF chosen on AP-000004 (file selection simulated with a DataTransfer, since the built-in browser cannot open a file picker) → Upload → "attached", history "Document attached"; Preview renders the PDF in Chrome's viewer inside the frame (sandboxed response, `SAMEORIGIN`); 375 px: no page overflow |
| Runtime (7, slice 3) | Browser against `finpilot_dev` via Vite | AP-000002 (seed-v5 workspace): "Matching has not run yet" → Run matching → "1 discrepancy", "1 exception opened", card "Billed more than received · M7" with expected 6.000 / found 10.000 and the next step; comparison row 10 / 10 / 6 / 0 / 6 / €180.00 / €180.00 with both quantity cells highlighted; "Exceptions of this invoice: 1 open, 0 resolved"; history "Matching run by Jordan Lee"; 375 px: no page overflow |
| Runtime (7, slice 4) | Browser against `finpilot_dev` via Vite, full correction loop | Queue: "Billed more than received · Open" on AP-000002; detail → note added (timeline "Note by Jordan Lee (AP Clerk)"); Receive goods on PO-000002 → "All" (4) → GR-000005; invoice shows "Match outdated" (WF-24); Run matching → "Matched · 1 exception resolved by this run", "0 open, 1 resolved"; exception "Resolved because the data was corrected: matching run 2", timeline Opened → Note → Resolved; queue "No open exceptions"; 375 px: no page overflow on queue and detail |
| Dev database | `flyway_schema_history` in `finpilot_dev` | V1–V13 applied, success (V5–V8 on 2026-11-16, V9–V10 on 2026-11-21, V11–V13 on 2026-11-25 at backend restarts); demo start via Vite proxy returns 201 with seed version 7 |
| Runtime (9, slice 3) | Extraction API via Vite proxy against `finpilot_dev` (demo reader) | Pallet sample: the consistency checks now also mark subtotal and unit price LOW (8 × 180.00 is not 1080.00); confirm, submit, own file, discard and audit as before |
| Runtime (9, slice 2) | Browser against `finpilot_dev` via Vite | Pallet sample: form filled, PO line linked, Confirm disabled, totals check flags the misread 8; both values ticked, 6 entered → lines add up; confirmed as AP-000006 with the file attached, submitted → Pending approval, Matched; own PDF → "not read" with manual entry (file selection simulated); clean sample needs no ticks; approver sees values without a form; discard; 7 of 10 left; audit labels; 375 px: no page overflow on list and review |
| Runtime (9, slice 1) | Extraction API via Vite proxy against `finpilot_dev` | Pallet sample read: quantity 8 LOW, due date UNKNOWN; preview PDF framed by this site only; confirmed with 6 → AP-000006 DRAFT, source AI_EXTRACTION, not matched, file attached, 11 accepted / 1 corrected; confirm again → `409`; submit → MATCHED; own PDF → FAILED `NOT_A_SAMPLE` with manual-entry hint; discard; audit without values; 7 of 10 readings left |
| Runtime (8, slice 3) | Browser against `finpilot_dev` via Vite | Phase exit criterion: new supplier FLOW-01 → PO-000006 issued → GR-000005 → AP-000006 submitted by Jordan → approved by Sam → payment-ready, all through the screens (form values set by script, native confirms stubbed); audit page shows every step; filters by record, identity and day, old range empty, clear; link opens GR-000005; 375 px: no page overflow |
| Runtime (8, slice 2) | Browser against `finpilot_dev` via Vite, full manual flow | AP-000002 submit → "Not submitted: matching run 2 found a blocking issue", run 2 shown; AP-000001 submitted → pending; Morgan: badge 3, own AP-000005 → maker-checker message; switch to Sam → form without the message, rejected with reason, badge 2; AP-000001 approved, clerk marked it payment-ready (native confirm stubbed); AP-000005 revised → revision 2, outdated, no discard, old request notes the revision; 375 px: no page overflow on queue, request and invoice; console only the expected 401/422/409 |
| Runtime (8, slice 1) | Approval API via Vite proxy against `finpilot_dev` | Queue AP-000004 (Jordan) and AP-000005 (Morgan); submit AP-000002 → `422 MATCHING_FAILED` with its SUBMIT run; submit AP-000001 → 201, evidence run 2 MATCHED; clerk approves → 403; Morgan on own AP-000005 → `409 SELF_APPROVAL_NOT_ALLOWED`, approves AP-000001 → 200, again → `409 INVALID_STATE`; Sam rejects AP-000005 (short reason 400, valid 200); AP-000001 → PAYMENT_READY; AP-000005 revise → revision 2 OUTDATED, discard → 409, resubmit → 201; history SUBMITTED → APPROVED → PAYMENT_READY with the comment's length only |
| Runtime (7, slice 2) | Exception API via Vite proxy against `finpilot_dev` | New demo: open queue = `UNIT_PRICE_MISMATCH` on AP-000003 and `QUANTITY_EXCEEDS_RECEIPTS` on AP-000002 with their explanations; note added → timeline "OPENED by Matching (run 1) → NOTE_ADDED by Jordan Lee"; receiving the remaining 4 on PO-000002 and re-matching → run 2 MATCHED, 1 exception resolved (`DATA_CORRECTED`, run 2); open queue left with the price mismatch |
| Runtime (7, slice 1) | Matching API via Vite proxy against `finpilot_dev` | AP-000001 (PO-000004) → MATCHED; AP-000002 (PO-000002) → EXCEPTION `QUANTITY_EXCEEDS_RECEIPTS` expected 6.000 actual 10.000; AP-000003 (PO-000003) → EXCEPTION `UNIT_PRICE_MISMATCH` expected 100.0000 actual 105.0000; list shows the new match statuses |
| Runtime (6, slice 1) | Invoice API via Vite proxy against `finpilot_dev` | Seeded AP-000001..3 drafts (PO-000004/2/3, stated totals 820.80 / 2142.00 / 567.00); created AP-000004 with "bp 2026 0411" → `linesTotal` 10.01 next to stated 10.00, possible duplicate AP-000001 (DRAFT); history shows INVOICE_CREATED by Jordan Lee |
| Runtime (5, slice 4) | Receipt API via Vite proxy against `finpilot_dev` | Seeded statuses RECEIVED/PARTIALLY_RECEIVED; PO-000002 progress 6 of 10; receiving 5 → `422 OVER_RECEIPT` ("at most 4.000 more"); receiving 4 → `201 GR-000005`, PO → RECEIVED; retry with the same key → `201`, `Idempotent-Replayed: true`, same receipt |
| Runtime (3.5) | `POST /api/v1/demo/sessions` against `finpilot_dev` | 201; audit starts with `WORKSPACE_SEEDED` (SYSTEM) then `SESSION_STARTED` |
| Runtime (4, slice 2) | Browser: reset to seed v2, switch to clerk, create supplier via form | client rule rejected `gmail.com`; lowercase code saved as `ACME-77`; detail page shown; `?q=acme` search; mobile 375 px: no page overflow (table scrolls inside its card) |
| Runtime (4, slice 1) | Supplier API via Vite proxy against `finpilot_dev` | V4 applied; seed v2 with 4 suppliers; create 201, update 200 (version 1), duplicate 409, deactivate 200, approver write 403; audit diffs recorded |
| Runtime (3.6) | Browser reset on `/app/workspace`; scheduled cleanup | 200 + success message; old workspace `EXPIRED`; new audit `WORKSPACE_SEEDED`, `WORKSPACE_RESET`; job ran after 1 min (nothing due yet) |
| Runtime | `GET /actuator/health` via Vite proxy | 200 UP |
| Isolation mutation check | planted unscoped lookup (then reverted) | caught by architecture test and by 3 runtime isolation tests |

*Not run:* backend dependency vulnerability scan (OWASP dependency-check not approved). Frontend dev tooling: `npm audit` reports 7 moderate findings in `minimatch` (lint chain, not shipped); fix awaits approval (see `docs/security-review.md`).

## Known defects and gaps

| # | Item | Severity | Plan |
|---|---|---|---|
| 1 | `CLAUDE.md` "Current milestone" still says *Phase 1 foundation only / do not implement finance modules*, and its stack line lists Docker Compose and Testcontainers | Docs (misleading for future sessions) | Proposed update awaiting your approval (CLAUDE.md is your instruction file) |
| 2 | `architecture.md` still lists Testcontainers and `infrastructure/docker-compose.yml` | Docs | Note the local-PostgreSQL decision there, or leave as historical — your call |
| 3 | ~~Reset isolation test (I-8) missing~~ | Closed | Added in 3.6 |
| 5 | Reset audit order is `WORKSPACE_SEEDED` then `WORKSPACE_RESET` (design said reset first) | Docs deviation | Accepted: the reset event needs the new identity, which the seed creates; security-design §9 updated |
| 6 | `suppliers.default_currency` is `varchar(3)` and `payment_terms_days` is `integer` (design: `char(3)`, `smallint`) | Docs deviation | Accepted for exact Hibernate validation; database-design §3.7 annotated |
| 7 | ~~Production JS bundle above 500 kB~~ | Closed | Route-level code splitting in Phase 10: main bundle 250 kB |
| 8 | ~~On phones the list tables scrolled sideways inside their card~~ | Closed | Labelled cards below 640 px (Phase 10) |
| 4 | Rate limits are in-memory (per instance) | Accepted limitation | Documented; revisit only if the deployment runs several instances |
| — | Fixed during Phase 3: constraint violations flushed by `AuditService` returned 500 instead of 409 | Fixed | `c9e867c`, regression test in `AuditLogIT` |

## Architectural decisions (implemented)

| Decision | Reason | Where |
|---|---|---|
| Modular monolith, `api / application / domain / persistence` per module | Clear boundaries without distributed complexity | backend packages |
| Local PostgreSQL, no Docker; tests use a dedicated `finpilot_test` database | Developer's environment; real PostgreSQL semantics in tests | README, `CleanTestDatabaseConfig` |
| Opaque session tokens, hash-only storage, no JWT/Spring Session | Instant revocation; DB leak yields no usable cookies | security-design §2 |
| Session-bound HMAC CSRF token + SameSite=Strict + Fetch Metadata | Three independent CSRF layers; no extra storage | security-design §4 |
| Workspace from session only; composite workspace FKs | Isolation enforced by service *and* database | database-design §1, §4 |
| Audit in the same transaction, append-only trigger | Change and audit commit or fail together; history immutable | V3, `AuditService` |
| Architecture rules as plain JUnit (no ArchUnit) | Same guarantee without a new dependency | `WorkspaceIsolationArchitectureTest` |
| Pluggable, versioned seeders in the workspace-creation transaction | Each module owns its demo data; a demo starts complete or not at all | `demo.seed`, business-workflows §5.1 |
| TanStack Query for server state, cache cleared on identity/workspace change | One identity never sees another identity's cached view; writes invalidate affected lists | `lib/queryClient.ts`, `SessionProvider` |
| React Hook Form + Zod mirroring server rules; server stays authoritative | Instant field feedback; server field errors land on the same fields | `features/suppliers/SupplierForm.tsx` |
| Three seeded identities incl. Finance Manager | Makes the identity-based maker-checker rule demonstrable | business-workflows §1 |

## Decisions approved in the Phase 2 refresh (`381111c`)


1. **BD-17** document preview inline with `CSP: sandbox` (business-workflows §6, security-design §10).
2. **BD-18** each matching result stores the tolerance it applied (database-design §3.15).
3. **BD-19** AI provider chosen in Phase 9 behind an interface; AI security boundaries (security-design §13).
4. Reason code renamed `MISSING_RECEIPT` → `MISSING_GOODS_RECEIPT`, table `ai_extractions` → `ai_extraction_results` (master roadmap names).
5. OpenAPI generated with springdoc-openapi from Phase 4 (new dependency; api-design §6).
6. Explicit prohibited-operations table and matching-status lifecycle (business-workflows §3.7–3.9).
7. Data-retention table (database-design §7) and reset handling of sessions, documents and generated data (security-design §9).
8. UI specs for the matching comparison, AI extraction review and finance assistant (ui-design §9–10).
9. *Still open:* update `CLAUDE.md` "Current milestone" (known defect 1) — needs your explicit go-ahead.

## Git references

| Commit | Content |
|---|---|
| `481679f` | Docs and repository baseline |
| `332531e` | Spring Boot scaffold, health, deny-by-default security |
| `074e058` | Local PostgreSQL, Flyway V1, integration tests |
| `065c611` | React frontend, system status |
| `101f209` | Phase 2 design documents |
| `2eb718f` | Roadmap update (earlier numbering) |
| `9ee2ccb` | Demo sessions and identities (Phase 3: 3.1–3.4) |
| `57411f6` | Workspace authorization and audit foundation (Phase 3) |
| `c9e867c` | Workspace isolation test harness (Phase 3: 3.7) |
| `381111c` | Roadmap reconciled with Phase 1–11; Phase 2 design refresh; this progress file |
| `8bf9141` | Synthetic seed framework (Phase 3: 3.5) |
| `18493a6` | Workspace reset and expiry cleanup (Phase 3: 3.6) |
| `514e79d` | Supplier backend (Phase 4 slice 1) |
| `b41ed7c` | Supplier screens (Phase 4 slice 2) |
| `45d828f` | Relational database design (design only) |
| `fce1c99` | Purchase-order backend (Phase 5 slice 1) |
| `09b1cfa` | Seed-version catalogue V6 (Phase 5 slice 2) |
| `3505b10` | Purchase-order screens (Phase 5 slice 3) |
| `c6c6500`, `08301d4` | Goods-receipt backend, PO short close (Phase 5 slice 4) |
| `5010e56` | Receipt screens (Phase 5 slice 5) |
| `73c41ea`, `be62aa8` | Invoice backend (Phase 6 slice 1) |
| `caeed5a` | Invoice screens (Phase 6 slice 2) |
| `ae9d3a4` | Documents backend (Phase 6 slice 3) |
| `2590b5a` | Document screens (Phase 6 slice 4) |
| `343abe8`, `dcc275d` | Matching engine (Phase 7 slice 1) |
| `7c1878b`, `2eb3470` | Exceptions backend (Phase 7 slice 2) |
| `47d1132` | Matching screens (Phase 7 slice 3) |
| `c46f36a` | Exception screens (Phase 7 slice 4) |
| `c8238d4`, `a1e082b`, `d4a91d2` | Approvals backend (Phase 8 slice 1) |
| `b7f1427` | Approval screens (Phase 8 slice 2) |
| `0c30a13`, `7fadf14` | Audit history (Phase 8 slice 3), sign-off |
| `2f67ffb`, `5596cb2` | Extraction backend (Phase 9 slice 1) |
| `8880ae4` | Extraction screens (Phase 9 slice 2) |
| `3ccb253`, `f490f15` | Provider comparison, Claude reader (Phase 9 slice 3) |
| `2b92812` | Discrepancy explanations (Phase 9 slice 4) |
| `f1feacd` | Finance assistant (Phase 9 slice 5) |

## Next recommended step

**Phase 10** — complete testing, security and UI polish (needs your go-ahead). Carried over from Phase 9: the live test of the Claude reader (needs your key in `.env`; approved up to USD 0.25), and the assistant slide-over panel (ui-design §10).

Open item: the SDK grew the packaged backend to 114 MB; watch start-up time and image size in Phase 11.

~~Open item: no seeded `PAYMENT_READY` and `REJECTED` invoice~~: closed by seed v8 (AP-000006, AP-000007).

~~Open item: orphan files after a failed after-commit delete~~: closed in Phase 10 (`OrphanDocumentSweep`).

~~Open item: production JS bundle above 500 KB~~: closed in Phase 10 (route-level code splitting, 250 kB).
