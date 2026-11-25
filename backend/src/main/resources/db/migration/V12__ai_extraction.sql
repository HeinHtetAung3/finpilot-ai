-- V12: AI invoice extraction (Phase 9). See docs/database-data-dictionary.md (Module K) and docs/api-design.md §3.11.
-- Upload first: a document is uploaded and read before any invoice exists. Nothing here is an invoice; only a human
-- confirmation creates a draft (BR-13), through the invoice module and its normal validation.

-- 1) Uploaded files that do not belong to an invoice (yet). The bytes are removed once the extraction failed, was
--    discarded, or was confirmed (the draft then owns its own copy in invoice_documents).
CREATE TABLE ai_extraction_documents (
    id                   uuid         NOT NULL,
    workspace_id         uuid         NOT NULL,
    storage_key          varchar(200) NOT NULL,
    original_filename    varchar(255) NOT NULL,
    media_type           varchar(50)  NOT NULL,
    size_bytes           bigint       NOT NULL,
    sha256               bytea        NOT NULL,
    uploaded_at          timestamptz  NOT NULL,
    uploaded_by_actor_id uuid         NOT NULL,
    content_removed_at   timestamptz  NULL,

    CONSTRAINT pk_ai_extraction_documents PRIMARY KEY (id),
    CONSTRAINT fk_ai_extraction_documents_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_ai_extraction_documents_workspace_id UNIQUE (workspace_id, id),
    CONSTRAINT uk_ai_extraction_documents_storage_key UNIQUE (storage_key),
    CONSTRAINT fk_ai_extraction_documents_uploaded_by
        FOREIGN KEY (workspace_id, uploaded_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT ck_ai_extraction_documents_filename CHECK (char_length(btrim(original_filename)) >= 1),
    CONSTRAINT ck_ai_extraction_documents_media_type
        CHECK (media_type IN ('application/pdf', 'image/png', 'image/jpeg')),
    CONSTRAINT ck_ai_extraction_documents_size CHECK (size_bytes BETWEEN 1 AND 5242880),
    CONSTRAINT ck_ai_extraction_documents_sha256 CHECK (octet_length(sha256) = 32)
);

CREATE INDEX ix_ai_extraction_documents_workspace_uploaded_by
    ON ai_extraction_documents (workspace_id, uploaded_by_actor_id);

-- 2) One attempt to read a document: technical outcome (status) and human decision (review_status) are separate.
CREATE TABLE ai_extraction_runs (
    id                     uuid         NOT NULL,
    workspace_id           uuid         NOT NULL,
    extraction_document_id uuid         NOT NULL,
    invoice_id             uuid         NULL,      -- the draft a human created from it; NULL again if that is discarded
    provider               varchar(40)  NOT NULL,
    model                  varchar(80)  NOT NULL,
    schema_version         integer      NOT NULL,
    status                 varchar(20)  NOT NULL DEFAULT 'PENDING',
    review_status          varchar(20)  NOT NULL DEFAULT 'NOT_REVIEWED',
    structured_output      jsonb        NULL,      -- schema-validated output, never raw provider text
    error_code             varchar(40)  NULL,
    safe_error_message     varchar(300) NULL,
    requested_by_actor_id  uuid         NOT NULL,
    reviewed_by_actor_id   uuid         NULL,
    created_at             timestamptz  NOT NULL,
    completed_at           timestamptz  NULL,
    reviewed_at            timestamptz  NULL,

    CONSTRAINT pk_ai_extraction_runs PRIMARY KEY (id),
    CONSTRAINT fk_ai_extraction_runs_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_ai_extraction_runs_workspace_id UNIQUE (workspace_id, id),
    CONSTRAINT fk_ai_extraction_runs_document
        FOREIGN KEY (workspace_id, extraction_document_id)
        REFERENCES ai_extraction_documents (workspace_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_ai_extraction_runs_invoice
        FOREIGN KEY (workspace_id, invoice_id) REFERENCES invoices (workspace_id, id)
        ON DELETE SET NULL (invoice_id),
    CONSTRAINT fk_ai_extraction_runs_requested_by
        FOREIGN KEY (workspace_id, requested_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT fk_ai_extraction_runs_reviewed_by
        FOREIGN KEY (workspace_id, reviewed_by_actor_id) REFERENCES demo_actors (workspace_id, id),
    CONSTRAINT ck_ai_extraction_runs_schema_version CHECK (schema_version > 0),
    CONSTRAINT ck_ai_extraction_runs_status CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED', 'TIMED_OUT')),
    CONSTRAINT ck_ai_extraction_runs_review_status
        CHECK (review_status IN ('NOT_REVIEWED', 'CONFIRMED', 'DISCARDED')),
    CONSTRAINT ck_ai_extraction_runs_completed CHECK ((status = 'PENDING') = (completed_at IS NULL)),
    CONSTRAINT ck_ai_extraction_runs_output CHECK ((status = 'SUCCEEDED') = (structured_output IS NOT NULL)),
    CONSTRAINT ck_ai_extraction_runs_output_object
        CHECK (structured_output IS NULL OR jsonb_typeof(structured_output) = 'object'),
    CONSTRAINT ck_ai_extraction_runs_error
        CHECK ((status IN ('FAILED', 'TIMED_OUT')) = (error_code IS NOT NULL AND safe_error_message IS NOT NULL)),
    -- A human decision always has a person and a time; only a successful reading can be confirmed.
    CONSTRAINT ck_ai_extraction_runs_reviewed
        CHECK ((review_status = 'NOT_REVIEWED') = (reviewed_at IS NULL)
           AND (review_status = 'NOT_REVIEWED') = (reviewed_by_actor_id IS NULL)),
    CONSTRAINT ck_ai_extraction_runs_confirmed CHECK (review_status <> 'CONFIRMED' OR status = 'SUCCEEDED'),
    CONSTRAINT ck_ai_extraction_runs_invoice CHECK (invoice_id IS NULL OR review_status = 'CONFIRMED')
);

-- A draft comes from at most one extraction.
CREATE UNIQUE INDEX uk_ai_extraction_runs_invoice ON ai_extraction_runs (invoice_id) WHERE invoice_id IS NOT NULL;
CREATE INDEX ix_ai_extraction_runs_workspace_created ON ai_extraction_runs (workspace_id, created_at DESC);
CREATE INDEX ix_ai_extraction_runs_workspace_document ON ai_extraction_runs (workspace_id, extraction_document_id);
CREATE INDEX ix_ai_extraction_runs_workspace_invoice ON ai_extraction_runs (workspace_id, invoice_id);
CREATE INDEX ix_ai_extraction_runs_workspace_requested_by
    ON ai_extraction_runs (workspace_id, requested_by_actor_id);
CREATE INDEX ix_ai_extraction_runs_workspace_reviewed_by
    ON ai_extraction_runs (workspace_id, reviewed_by_actor_id);

-- 3) Each value that was read, its confidence, and what the human did with it.
CREATE TABLE ai_extracted_fields (
    id                uuid          NOT NULL,
    workspace_id      uuid          NOT NULL,
    extraction_run_id uuid          NOT NULL,
    field_path        varchar(100)  NOT NULL,
    extracted_value   varchar(500)  NULL,          -- NULL = not found in the document
    confidence        numeric(4, 3) NULL,
    review_state      varchar(20)   NOT NULL DEFAULT 'UNREVIEWED',
    corrected_value   varchar(500)  NULL,

    CONSTRAINT pk_ai_extracted_fields PRIMARY KEY (id),
    CONSTRAINT fk_ai_extracted_fields_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE CASCADE,
    CONSTRAINT uk_ai_extracted_fields_path UNIQUE (extraction_run_id, field_path),
    CONSTRAINT fk_ai_extracted_fields_run
        FOREIGN KEY (workspace_id, extraction_run_id)
        REFERENCES ai_extraction_runs (workspace_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_ai_extracted_fields_path CHECK (field_path ~ '^[a-zA-Z]+(\[[0-9]{1,2}\]\.[a-zA-Z]+)?$'),
    CONSTRAINT ck_ai_extracted_fields_confidence CHECK (confidence BETWEEN 0 AND 1),
    CONSTRAINT ck_ai_extracted_fields_review_state
        CHECK (review_state IN ('UNREVIEWED', 'ACCEPTED', 'CORRECTED', 'REJECTED')),
    CONSTRAINT ck_ai_extracted_fields_corrected
        CHECK ((review_state = 'CORRECTED') = (corrected_value IS NOT NULL))
);

CREATE INDEX ix_ai_extracted_fields_workspace_run ON ai_extracted_fields (workspace_id, extraction_run_id);

-- 4) One row per provider call, for quotas and the global budget. Survives its workspace (D-K1), so deleting or
--    resetting a demo cannot refund the daily budget. STARTED rows hold the reserved worst-case cost until the call
--    ends, so parallel calls cannot overshoot; a crash leaves the reservation counted, which is the safe direction.
CREATE TABLE ai_usage_records (
    id                 uuid           NOT NULL,
    workspace_id       uuid           NULL,
    operation          varchar(20)    NOT NULL,
    provider           varchar(40)    NOT NULL,
    model              varchar(80)    NOT NULL,
    input_tokens       integer        NOT NULL DEFAULT 0,
    output_tokens      integer        NOT NULL DEFAULT 0,
    estimated_cost_usd numeric(12, 6) NOT NULL DEFAULT 0,
    outcome            varchar(20)    NOT NULL,
    latency_ms         integer        NULL,
    created_at         timestamptz    NOT NULL,

    CONSTRAINT pk_ai_usage_records PRIMARY KEY (id),
    CONSTRAINT fk_ai_usage_records_workspace
        FOREIGN KEY (workspace_id) REFERENCES demo_workspaces (id) ON DELETE SET NULL,
    CONSTRAINT ck_ai_usage_records_operation CHECK (operation IN ('EXTRACTION', 'EXPLANATION', 'ASSISTANT')),
    CONSTRAINT ck_ai_usage_records_tokens CHECK (input_tokens >= 0 AND output_tokens >= 0),
    CONSTRAINT ck_ai_usage_records_cost CHECK (estimated_cost_usd >= 0),
    CONSTRAINT ck_ai_usage_records_outcome
        CHECK (outcome IN ('STARTED', 'SUCCEEDED', 'FAILED', 'TIMED_OUT', 'REJECTED_QUOTA')),
    CONSTRAINT ck_ai_usage_records_latency CHECK (latency_ms >= 0)
);

CREATE INDEX ix_ai_usage_records_created ON ai_usage_records (created_at);
CREATE INDEX ix_ai_usage_records_workspace_created ON ai_usage_records (workspace_id, created_at);
