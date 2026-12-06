-- V110 restricted PR state to OPEN, which contradicts the closed D11 contract.
-- Keep V110 immutable and widen the constraint for already migrated databases.
ALTER TABLE vpcr_content_version DROP CONSTRAINT ck_vpcr_version_pr_state;

ALTER TABLE vpcr_content_version ADD CONSTRAINT ck_vpcr_version_pr_state
    CHECK (pr_state IN ('OPEN', 'DRAFT', 'MERGED', 'CLOSED'));
