-- V11: approval requests and decisions (Phase 8). See docs/database-data-dictionary.md (Module I) and
-- docs/business-workflows.md §3.6 (WF-50..WF-54).
-- Maker-checker lives in the database too: a decision carries a copy of the submitter that a composite FK proves
-- correct, and a CHECK makes "decider = submitter" impossible, whatever the application does.

CREATE TABLE approval_requests (
    id                         uuid        NOT NULL,
    workspace_id               uuid        NOT NULL,
    invoice_id                 uuid        NOT NULL,
    invoice_revision           integer     NOT NULL,
    matching_run_id            uuid        NOT NULL,   -- the SUBMIT run: evidence at submission
    submitted_by_actor_id      uuid        NOT NULL,
    assigned_approver_actor_id uuid        NULL,       -- optional routing (D-I1); NULL = any other approver
    submitted_at               timestamptz NOT NULL,
    status                     varchar(20) NOT NULL DEFAULT 'PENDING',
    decided_at                 timestamptz NULL,
    version                    bigint      NOT NULL DEFAULT 0,

    CONSTRAINT pk_approval_requests PRIMARY KEY (id),
    CONSTRAINT fk_approval_requests_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_approval_requests_workspace_id UNIQUE (workspace_id, id),
    -- Target of the decision FK: (request, submitter) pairs that really exist.
    CONSTRAINT uk_approval_requests_workspace_id_submitter UNIQUE (workspace_id, id, submitted_by_actor_id),
    CONSTRAINT uk_approval_requests_revision UNIQUE (invoice_id, invoice_revision),
    -- Cascades only matter for workspace cleanup (the application never deletes an invoice with approval history);
    -- they keep that multi-path delete valid whatever order PostgreSQL cascades in.
    CONSTRAINT fk_approval_requests_invoice
        FOREIGN KEY (workspace_id, invoice_id) REFERENCES invoices (workspace_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_approval_requests_run
        FOREIGN KEY (workspace_id, matching_run_id) REFERENCES matching_runs (workspace_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_approval_requests_submitted_by
        FOREIGN KEY (workspace_id, submitted_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT fk_approval_requests_assigned
        FOREIGN KEY (workspace_id, assigned_approver_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT ck_approval_requests_revision CHECK (invoice_revision >= 1),
    CONSTRAINT ck_approval_requests_assigned_not_submitter
        CHECK (assigned_approver_actor_id IS NULL OR assigned_approver_actor_id <> submitted_by_actor_id),
    CONSTRAINT ck_approval_requests_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT ck_approval_requests_decided CHECK ((status = 'PENDING') = (decided_at IS NULL)),
    CONSTRAINT ck_approval_requests_version CHECK (version >= 0)
);

-- WF-51: at most one pending request per invoice.
CREATE UNIQUE INDEX uk_approval_requests_pending ON approval_requests (invoice_id) WHERE status = 'PENDING';
CREATE INDEX ix_approval_requests_workspace_status_submitted
    ON approval_requests (workspace_id, status, submitted_at);
CREATE INDEX ix_approval_requests_workspace_assigned_pending
    ON approval_requests (workspace_id, assigned_approver_actor_id) WHERE status = 'PENDING';
CREATE INDEX ix_approval_requests_workspace_invoice ON approval_requests (workspace_id, invoice_id);
CREATE INDEX ix_approval_requests_workspace_run ON approval_requests (workspace_id, matching_run_id);
CREATE INDEX ix_approval_requests_workspace_submitted_by ON approval_requests (workspace_id, submitted_by_actor_id);

CREATE TABLE approval_decisions (
    id                    uuid         NOT NULL,
    workspace_id          uuid         NOT NULL,
    approval_request_id   uuid         NOT NULL,
    submitted_by_actor_id uuid         NOT NULL,  -- intentional copy, proven by the composite FK below
    decided_by_actor_id   uuid         NOT NULL,
    decision              varchar(20)  NOT NULL,
    reason                varchar(500) NULL,       -- rejection reason / optional approval comment
    decided_at            timestamptz  NOT NULL,

    CONSTRAINT pk_approval_decisions PRIMARY KEY (id),
    CONSTRAINT fk_approval_decisions_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_approval_decisions_workspace_id UNIQUE (workspace_id, id),
    -- WF-51/WF-54: one decision per request, also under concurrent decisions.
    CONSTRAINT uk_approval_decisions_request UNIQUE (approval_request_id),
    CONSTRAINT fk_approval_decisions_request
        FOREIGN KEY (workspace_id, approval_request_id, submitted_by_actor_id)
        REFERENCES approval_requests (workspace_id, id, submitted_by_actor_id) ON DELETE CASCADE,
    CONSTRAINT fk_approval_decisions_decided_by
        FOREIGN KEY (workspace_id, decided_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    -- WF-52: the checker is never the maker.
    CONSTRAINT ck_approval_decisions_maker_checker CHECK (decided_by_actor_id <> submitted_by_actor_id),
    CONSTRAINT ck_approval_decisions_decision CHECK (decision IN ('APPROVED', 'REJECTED')),
    -- WF-53: a rejection needs a real reason.
    CONSTRAINT ck_approval_decisions_reason
        CHECK (decision = 'APPROVED' OR (reason IS NOT NULL AND char_length(btrim(reason)) >= 10))
);

CREATE INDEX ix_approval_decisions_workspace_decided_by ON approval_decisions (workspace_id, decided_by_actor_id);
CREATE INDEX ix_approval_decisions_workspace_request_submitter
    ON approval_decisions (workspace_id, approval_request_id, submitted_by_actor_id);

CREATE TRIGGER trg_approval_decisions_immutable
    BEFORE UPDATE ON approval_decisions FOR EACH ROW EXECUTE FUNCTION reject_update();

-- Seed version 7 submits two invoices on PO-000001, one by the AP Clerk and one by the Finance Manager (scenario 6).
INSERT INTO demo_seed_versions (seed_version, description, introduced_in) VALUES
    (7, 'Seed 6 + two invoices on PO-000001 pending approval (submitted by the AP Clerk and the Finance Manager)',
     'Phase 8');
