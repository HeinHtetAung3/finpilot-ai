-- V13: a total order for audit events. Two events written within one clock tick had the same occurred_at and were then
-- ordered by their random id, so a timeline could show them swapped (e.g. WORKSPACE_SEEDED after WORKSPACE_RESET).
-- The column is filled by the database in insertion order and cannot be supplied by the application.
-- Existing rows are numbered by the table rewrite; the append-only trigger only concerns UPDATE statements.

ALTER TABLE audit_logs ADD COLUMN seq bigint GENERATED ALWAYS AS IDENTITY;

ALTER TABLE audit_logs ADD CONSTRAINT uk_audit_logs_seq UNIQUE (seq);
