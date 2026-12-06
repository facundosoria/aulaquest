-- A VPCR challenge has no Git repository and no template, so its row is born READY
-- without a version commit: createVpcrReady sets provisioning_status = 'READY' and
-- repository_url = '' (PracticalChallengeService). The V53 check predates VPCR and
-- rejects that row; the creation answered a misleading 409 "The challenge or attempt
-- already exists" from the generic DataIntegrityViolation handler.
--
-- Extend the check the same way V163 extended the attempts check: a READY row still
-- carries its version commit unless it is a VPCR row, identified by the empty
-- repository_url. That value is written by createVpcrReady alone; every other path
-- reserves a real repository (reserveRepository). Verify on the target database
-- before applying:
--   SELECT count(*) FROM practical_challenges WHERE repository_url = '';
-- The new condition is more lax than the old one, so the migration validates every
-- existing row.
ALTER TABLE practical_challenges DROP CONSTRAINT ck_challenge_provisioning_ready_sha;

ALTER TABLE practical_challenges ADD CONSTRAINT ck_challenge_provisioning_ready_sha
    CHECK (provisioning_status <> 'READY'
        OR version_commit_sha IS NOT NULL
        OR repository_url = '');

COMMENT ON CONSTRAINT ck_challenge_provisioning_ready_sha ON practical_challenges IS
    'A READY row carries its version commit, unless it is a VPCR review challenge, which has no repository (repository_url is the empty string).';
