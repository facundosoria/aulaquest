-- Asynchronous provisioning of the student workspace of an attempt (spec 5.3, contract C3).
-- A row is PROVISIONING while a background job creates its student repository and FAILED when the
-- job gives up; every existing row is READY.
-- Additive: the new columns default so no reader of an existing row changes behaviour.

ALTER TABLE attempts ADD COLUMN provisioning_status varchar(16) NOT NULL DEFAULT 'READY';
ALTER TABLE attempts ADD COLUMN provisioning_error_code varchar(64);
ALTER TABLE attempts ADD COLUMN provisioning_updated_at timestamp(6) with time zone;
ALTER TABLE attempts ADD COLUMN provisioning_attempts integer NOT NULL DEFAULT 0;
ALTER TABLE attempts ADD COLUMN provisioning_claimed_until timestamp(6) with time zone;
-- Token of the run that holds the lease. Every state or terminal write of the
-- provisioning is fenced by it, so a stale run whose lease expired can never flip
-- a row that a live run is working on.
ALTER TABLE attempts ADD COLUMN provisioning_claim_token varchar(36);

ALTER TABLE attempts ADD CONSTRAINT ck_attempt_provisioning_status
    CHECK (provisioning_status IN ('PROVISIONING', 'READY', 'FAILED'));
-- A READY workspace attempt always points at its repository (V46 made the column nullable for the
-- asynchronous window); an inline attempt is solved in the browser, so it is READY without one.
ALTER TABLE attempts ADD CONSTRAINT ck_attempt_provisioning_ready_repository
    CHECK (provisioning_status <> 'READY' OR repository_url IS NOT NULL OR inline_grading_version_id IS NOT NULL);

-- The sweeper finds rows to claim by status and lease.
CREATE INDEX ix_attempt_provisioning_due
    ON attempts (provisioning_status, provisioning_claimed_until);
