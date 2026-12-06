-- Asynchronous provisioning of the challenge template repository (spec 5.2).
-- A row is PROVISIONING while a background job creates its repository and FAILED when the job gives up;
-- every existing row is READY.
-- Additive: the new columns default so no reader of an existing row changes behaviour.

ALTER TABLE practical_challenges ADD COLUMN provisioning_status varchar(16) NOT NULL DEFAULT 'READY';
ALTER TABLE practical_challenges ADD COLUMN provisioning_error_code varchar(64);
ALTER TABLE practical_challenges ADD COLUMN provisioning_updated_at timestamp(6) with time zone;
ALTER TABLE practical_challenges ADD COLUMN provisioning_attempts integer NOT NULL DEFAULT 0;
ALTER TABLE practical_challenges ADD COLUMN provisioning_claimed_until timestamp(6) with time zone;
-- Token of the run that holds the lease. Every state or terminal write of the provisioning is fenced
-- by it, so a stale run whose lease expired can never flip a row that a live run is working on.
ALTER TABLE practical_challenges ADD COLUMN provisioning_claim_token varchar(36);
ALTER TABLE practical_challenges ADD COLUMN provisioning_baseline_matches boolean;

-- The version commit only exists once the repository was generated; a READY row always carries it.
ALTER TABLE practical_challenges ALTER COLUMN version_commit_sha DROP NOT NULL;

ALTER TABLE practical_challenges ADD CONSTRAINT ck_challenge_provisioning_status
    CHECK (provisioning_status IN ('PROVISIONING', 'READY', 'FAILED'));
ALTER TABLE practical_challenges ADD CONSTRAINT ck_challenge_provisioning_ready_sha
    CHECK (provisioning_status <> 'READY' OR version_commit_sha IS NOT NULL);

-- The sweeper finds rows to claim by status and lease.
CREATE INDEX ix_challenge_provisioning_due
    ON practical_challenges (provisioning_status, provisioning_claimed_until);
