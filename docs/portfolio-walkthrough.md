# Portfolio walkthrough

How to present FinPilot AI in an interview or a portfolio. Everything here describes what is built and tested; the
demo uses synthetic data only.

## Descriptions

**One line:** An accounts-payable workflow demo, from purchase order to payment-ready invoice, with deterministic
three-way matching and maker-checker approval, built as a secure multi-tenant Spring Boot and React app.

**Short (CV / LinkedIn):** FinPilot AI is a public, interactive demo of accounts payable. Each visitor gets an
isolated, temporary workspace and can act as clerk, approver or finance manager. Invoices are matched line by line
against purchase orders and goods receipts with versioned rules; mismatches become exceptions that block approval
until the data is fixed, and nobody can approve their own submission. Java 21, Spring Boot 4, PostgreSQL, Flyway,
React 19, TypeScript, Tailwind; about 1,000 automated tests including Playwright end-to-end tests.

## Five-minute demo script

1. **Landing → Try Interactive Demo.** A private workspace is created on the server, seeded with suppliers, POs,
   receipts and invoices. Point at the DEMO banner and the expiry: workspaces last four hours, then are deleted.
2. **Dashboard and Task list.** What is waiting for the identity you act as. The counts and the rows come from the
   same stage rules, so they always agree.
3. **Invoice AP-000002 → Matching tab.** It bills 10 units but only 6 were received. Matching is deterministic and
   versioned (`rules v1`, price tolerance shown); the table shows invoiced, ordered, received and already-billed
   quantities per line. The exception blocks submission.
4. **Fix it.** Open the PO, record the missing receipt of 4, return to the invoice and run matching again: the
   result is outdated by the new receipt, the rerun matches and the exception closes itself.
5. **Submit, then switch identity** in the profile menu to Sam Rivera (Approver) and approve. Then switch back to
   the clerk: the clerk cannot decide their own submission; the server refuses it even if the button were forced.
6. **Audit history and Reports.** Every step above is in the append-only audit; Reports aggregates the workspace
   live, per currency.

## Talking points

| Topic | What to say |
|---|---|
| Why a modular monolith | One deployable keeps transactions simple (a finance change and its audit row commit together). Modules have their own api/application/domain/persistence layers, so a split later would follow existing seams. |
| Multi-tenancy | The workspace is resolved from the session on the server; clients never send it. Every query filters by it, composite foreign keys stop cross-workspace references in the database itself, and an isolation suite calls every endpoint from a second workspace. |
| Money | `BigDecimal` with fixed scale and explicit rounding; totals stay per currency because adding EUR to GBP is meaningless without a rate. |
| Matching | Rules are code, versioned and explainable: each discrepancy has a code, expected and found values, and a next step. "Billed elsewhere" stops the same receipt being billed twice. |
| Maker-checker | Enforced in the service layer and tested at the API, not just hidden in the UI. Rejections need a reason. |
| AI boundaries | AI only proposes: a document reader suggests field values a person confirms, and the assistant answers read-only questions. No AI decides matches or approvals. The public demo runs a free deterministic mode. |
| Security | First-party `__Host-` cookie with `SameSite=Strict`, HMAC CSRF tokens rotated on identity switch, deny-by-default, rate limits, upload sniffing and private storage, strict CSP, a production start-up check that refuses to run without database TLS. |
| Testing | Integration tests run on real PostgreSQL rather than an in-memory substitute, so constraints and SQL are tested for real. New tests are proven by breaking the guarded code and watching them fail. |
| Trade-offs I would revisit at scale | In-memory rate limits (fine for one instance), document storage on the host's disk (emptied on restart on the free tier), no export. |

## Likely questions

- **Why not microservices?** The domain is one consistency boundary (an invoice, its matching run, its exceptions and
  its approval change together). Splitting it would add distributed transactions for no benefit at this size.
- **How do you stop one visitor seeing another's data?** Server-side workspace on every read and write, database
  constraints that make cross-workspace links impossible, and automated tests for every endpoint.
- **What happens if two people edit the same record?** Optimistic locking: the stale save gets `409 VERSION_CONFLICT`
  and the UI explains that someone changed the record and offers to reload the latest version.
- **Where would AI add value next?** Proposing exception resolutions for a person to accept, still never deciding.
