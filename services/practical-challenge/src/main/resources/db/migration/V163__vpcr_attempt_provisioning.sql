-- A VPCR attempt is solved inline and has no workspace repository, so it is
-- READY without a repository URL or an inline grading version. The original
-- V54 check predates VPCR and rejects that row. Extend it for the pinned VPCR
-- content version and index the new foreign key for reverse lookups.
ALTER TABLE attempts DROP CONSTRAINT ck_attempt_provisioning_ready_repository;

ALTER TABLE attempts ADD CONSTRAINT ck_attempt_provisioning_ready_repository
    CHECK (provisioning_status <> 'READY'
        OR repository_url IS NOT NULL
        OR inline_grading_version_id IS NOT NULL
        OR vpcr_content_version_id IS NOT NULL);

CREATE INDEX ix_attempt_vpcr_content_version
    ON attempts (vpcr_content_version_id);
