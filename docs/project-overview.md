# FinPilot AI — Project Overview

**Status:** Proposed baseline for implementation  
**Product:** AI-Powered Finance Operations & Invoice Intelligence Platform  
**Primary use:** Public interactive software-engineering portfolio demonstration

## Vision
Build a deployed, production-style, full-stack Accounts Payable (AP) application that a recruiter can open, explore and test using synthetic finance data. The project must demonstrate practical Java/Spring Boot engineering, React/TypeScript frontend development, data modeling, security, reliable business workflows, AI integration, testing and deployment. It is a **demonstration system**, not software for real financial transactions.

## Target users
- **Portfolio visitor:** Enters an isolated demo without registration, explores seeded examples and performs selected operations.
- **Demo AP clerk:** Creates suppliers, POs, receipts and invoices; reviews extracted fields; submits invoices.
- **Demo approver:** Reviews, approves or rejects eligible invoices, with role restrictions.
- **Developer / interviewer:** Inspects GitHub, architecture diagrams, API docs and tests.

A visitor must be able to exercise both maker and approver flows, **but not approve their own submission under the same identity**. Use a clearly labeled demo role-switch workflow backed by server-side identities/authorization, with an audit trail.

## Key use cases
1. Explore dashboard metrics and recent invoices.
2. Create and edit a fictional supplier.
3. Create a PO with line items and receive some/all goods.
4. Upload a synthetic invoice and review AI-extracted fields (or use a deterministic example when the AI provider is unavailable).
5. Match invoice to PO and receipts, inspect mismatches and resolve exceptions.
6. Submit an eligible invoice for approval, then approve or reject using a separate demo identity.
7. Review an audit timeline and reset the isolated workspace.
8. Ask an AI assistant questions limited to permitted workspace records (post-MVP).

## Scope and priorities
**MVP (P0):** Demo access, per-visitor isolation, seeded data, reset, dashboard, suppliers, POs and items, goods receipts, invoices and items, deterministic matching, exceptions, approval decisions, audit logs and coherent responsive UI.  
**Post-MVP (P1):** AI invoice extraction with review, grounded assistant, richer reporting.  
**Later (P2):** Advanced anomaly detection, optional background jobs and eventing if clearly justified.

## Non-goals
- No production accounting ledger, ERP integrations or real vendor onboarding.
- No banking transfers, payment execution or real supplier emails.
- No real personal or financial data in public demo workspaces.
- No microservices, Kubernetes or streaming infrastructure in the first release.

## Portfolio deliverables
- Public live demo with easy entry and clear DEMO labeling.
- Source repository with clean commit history and README.
- Architecture diagram, ERD, API documentation and business rules.
- Automated unit, integration and end-to-end tests.
- CI pipeline, deployment instructions, and a brief demo walkthrough.

## Success criteria
A new visitor can complete the complete sample invoice lifecycle without registration; another visitor cannot read or mutate their records; matching and approval outcomes are explainable and tested; reset reliably restores fixtures; the application works in a deployed environment; source code and decisions are understandable to an interviewer.
