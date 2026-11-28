-- Seed version 8 (business-workflows §5.1 target content): every invoice status exists in a fresh demo workspace.
-- Data only: the catalogue row that WorkspaceSeedService.SEED_VERSION 8 refers to. No schema change.
INSERT INTO demo_seed_versions (seed_version, description, introduced_in) VALUES
    (8, 'Seed 7 + PO-000006 fully received with AP-000006 approved and payment-ready and AP-000007 rejected',
     'Phase 10');
