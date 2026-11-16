# FinPilot AI — Business Requirements Document (BRD)

**Version:** 0.1 — Proposed MVP baseline; review decisions before coding  
**Product type:** Fictional accounts payable demonstration  
**Data:** Synthetic only

## 1. Business goal
Demonstrate the full AP lifecycle: supplier → purchase order → goods receipt → invoice → validation/matching → exceptions → approval → payment-ready status (never payment execution). Improve visibility, consistency and auditability relative to disconnected manual steps.

## 2. Personas and authorization
- **AP_CLERK:** Manage suppliers, POs, receipts and invoices; run matching; resolve permitted exceptions; submit invoices. Cannot approve own invoices.
- **APPROVER:** View and decide eligible approval requests; cannot self-approve submissions. May reject with reason.
- **DEMO_VIEWER:** Optional limited role for quick exploration.
- **SYSTEM:** Performs seed/reset/expiration operations; not a user-selectable business identity.

A visitor may change between clearly labeled demo clerk and demo approver *identities* to demonstrate both sides. The backend must distinguish actors and enforce maker-checker separation. The UI role switch alone does not confer permissions.

## 3. Functional requirements and acceptance criteria
| ID | Priority | Requirement | Testable acceptance criteria |
|---|---|---|---|
| BR-01 | P0 | Start demo | Visiting the app and selecting “Try Demo” creates/opens a server-backed, isolated workspace and session without registration. |
| BR-02 | P0 | Sample data | New workspace contains coherent fictional supplier, PO, receipt, invoice and exception records. |
| BR-03 | P0 | Suppliers | Clerk can list/create/edit/deactivate suppliers; historical references are preserved; duplicate supplier identifiers are prevented within a workspace. |
| BR-04 | P0 | POs | Clerk can create draft PO with ≥1 line, positive quantities and non-negative monetary values, then issue it; issued line changes are restricted/audited. |
| BR-05 | P0 | Receipts | Clerk records quantities against issued PO lines; over-receipt is rejected under MVP default policy; partial receipts are allowed. |
| BR-06 | P0 | Invoices | Clerk creates/edits draft invoice header and lines, associates supplier/PO, uploads allowed synthetic document, and cannot change a decided invoice without an explicit revision workflow. |
| BR-07 | P0 | Matching | Deterministic, versioned result compares supplier, PO lines, invoice quantities/prices and cumulative eligible receipts; returns reason codes and details. |
| BR-08 | P0 | Exceptions | Blocking discrepancies are created/updated; actions and resolutions require reasons and are audited; blocked invoice cannot be approved. |
| BR-09 | P0 | Approval | Eligible invoice can be submitted; authorized approver distinct from submitter can approve/reject; reject requires reason; decision is immutable and auditable. |
| BR-10 | P0 | Audit | Actions display actor, workspace, action, timestamp, entity, relevant before/after metadata; never expose secrets/document contents. |
| BR-11 | P0 | Reset | Only current workspace is reset, with confirmation; seeded baseline restored and previous demo session remains consistently scoped or is replaced atomically. |
| BR-12 | P0 | Dashboard | Counts and totals are computed from current workspace records and reflect changes. |
| BR-13 | P1 | AI extraction | Validate file, extract schema-constrained fields, show confidence/unknown markers, require human confirmation before posting. |
| BR-14 | P1 | Assistant | Answers use only retrieved authorized workspace data; declines unsupported conclusions; usage is capped. |
| BR-15 | P0 | Public safety | No real payments, external supplier messaging or cross-workspace data access. |

## 4. Recommended MVP state machines
**PO:** DRAFT → ISSUED → PARTIALLY_RECEIVED → RECEIVED; cancellation only under explicit guardrails.  
**Invoice:** DRAFT → REVIEW_REQUIRED → MATCHED or EXCEPTION → PENDING_APPROVAL → APPROVED or REJECTED → PAYMENT_READY (status only).  
**Exception:** OPEN → RESOLVED or WAIVED (waivers require permitted actor, explanation and rerun of eligibility checks).  
**Approval request:** PENDING → APPROVED or REJECTED (no silent edits after decision).

Treat these as proposed enums; finalize transition table with integration tests before implementing business modules. Separate invoice lifecycle from matching status if the design makes the state model simpler. An extracted invoice is never auto-approved.

## 5. Three-way matching business rules (MVP defaults; confirm before coding)
| Rule | Suggested baseline | Example result code |
|---|---|---|
| Supplier/PO | Invoice supplier must match linked PO supplier, in same workspace. | SUPPLIER_MISMATCH |
| PO existence | PO must be issued and linked; each invoice item must map to a PO item. | PO_NOT_FOUND / LINE_NOT_FOUND |
| Receipts | Compare invoiced quantity to **unbilled eligible received** quantity for PO line (avoid double billing across invoices). Partial receipts supported. | QUANTITY_EXCEEDS_RECEIPTS |
| Unit price | MVP tolerance 0% by default; later configurable explicitly. Use `BigDecimal` and currency-aware rounding. | UNIT_PRICE_MISMATCH |
| Duplicate | Flag same workspace + supplier + normalized invoice number; enforce uniqueness for accepted non-void invoices as appropriate. | DUPLICATE_INVOICE |
| Currency | PO and invoice currency must match for MVP (no FX conversion). | CURRENCY_MISMATCH |
| Totals | Invoice line totals, subtotal, tax and total must reconcile according to documented rounding rules. | TOTAL_MISMATCH |
| Missing documents | Absence of required PO/receipt results in a blocking exception, not automatic approval. | MISSING_RECEIPT |

The matching engine must be deterministic and isolated from LLM output. Recalculate when relevant input data changes. Prevent race conditions in concurrent matching/submission using transactional safeguards and constraints. Document how returns, partial invoicing and tax treatment work; defer complex variants when necessary.

## 6. Approval policy
- Only invoices with no unresolved **blocking** exceptions and validated required fields can be submitted.
- An `APPROVER` identity different from the submitting `AP_CLERK` identity decides the request (maker-checker control).
- Duplicate decision attempts and invalid transitions must be rejected reliably.
- Rejections require a reason; approval decisions capture actor and time.
- Approved invoices may become PAYMENT_READY, without creating payment orders or transferring funds.

## 7. Non-functional requirements
- **Isolation:** All workspace-owned queries and mutations are server-scoped; negative cross-tenant API tests are mandatory.
- **Security:** Secure HttpOnly session cookies, CSRF protection for cookie-authenticated mutations, secure SameSite strategy, HTTPS in deployment, server-side RBAC, file size/MIME/content checks, no public object-bucket access.
- **Reliability:** API requests validated, consistent errors, transactional finance updates and idempotent handling where needed.
- **AI safety/cost:** Rate/size/token limits, per-workspace quotas, timeouts, no secrets in prompts/logs, sanitized document text treated as untrusted input; functional non-AI fallback for demo.
- **Performance:** Reasonable demo usability; define measurable response-time and load targets after profiling rather than pretending measured SLAs exist.
- **Maintainability:** Modular code, Flyway migrations, documented API and tests, understandable Git history.
- **Accessibility:** Semantic controls, keyboard accessibility, validation feedback, responsive layouts.
- **Retention:** Short-lived sessions and automatic cleanup of expired demo workspaces, documents and derived AI outputs.

## 8. End-to-end demonstration scenarios
1. **Happy path:** Create supplier → PO → full receipt → invoice → match → submit as clerk → approve as separate approver → payment-ready; audit confirms events.
2. **Partial receipt:** PO quantity 10, received 6, invoice quantity 10 → blocking quantity exception; receive remaining 4 and rerun matching → eligible.
3. **Price mismatch:** PO price 100.00, invoice price 105.00 at 0% tolerance → exception; correct draft invoice and rerun.
4. **Duplicate:** Same supplier and normalized invoice number in one workspace → detect and block.
5. **Isolation:** Workspace A's IDs supplied by workspace B yield not-found/forbidden without disclosure; B unaffected.
6. **Approval restriction:** Clerk cannot approve own submission and an already decided request cannot be decided again.
7. **Reset:** Modified workspace returns to baseline; other active workspaces remain unchanged.
8. **AI unavailable:** User can still enter/review invoice manually and continue deterministic workflow.

## 9. Decisions to confirm before Phase 4
- Tax representation: per-line vs invoice-level; rounding and allowed currency codes.
- Partial invoice allocation and preventing double billing across invoices.
- Whether price tolerances are global or supplier/PO-specific (default 0% initially).
- Whether exception waivers are allowed in the demo MVP (safer to defer initially).
- Reset retention behavior: discard audit on reset or retain an administrative reset event in a separate operational log.
- Attachment size and supported MIME types (proposal: PDF, PNG, JPEG; set conservative size cap).
