-- Copy a published challenge into another course cohort (F-07).
-- Provenance stays on the copy: which challenge and academic version it came from,
-- and who authored that origin. It never grants access on its own.

-- Idempotent: V151 dropped these on environments that already ran the retired marketplace copy.
ALTER TABLE challenge
    ADD COLUMN IF NOT EXISTS source_challenge_id UUID REFERENCES challenge (id),
    ADD COLUMN IF NOT EXISTS source_version INTEGER,
    ADD COLUMN IF NOT EXISTS source_author_id UUID;

COMMENT ON COLUMN challenge.source_challenge_id IS
    'Origin challenge of a cohort copy; NULL for an authored challenge.';
COMMENT ON COLUMN challenge.source_version IS
    'Academic version of the origin challenge copied; NULL for an authored challenge.';
COMMENT ON COLUMN challenge.source_author_id IS
    'Author of the origin challenge; provenance only, never an access rule.';

-- Copy operation journal: one row per accepted copy request. The destination
-- challenge is reserved in the same transaction that journals the operation.
CREATE TABLE IF NOT EXISTS challenge_copy_operation (
    id                            UUID         PRIMARY KEY,
    organization_id               UUID         NOT NULL,
    idempotency_key               VARCHAR(128) NOT NULL,
    requester_id                  UUID         NOT NULL,
    destination_challenge_id      UUID         NOT NULL UNIQUE REFERENCES challenge (id),
    destination_course_cohort_id  UUID         NOT NULL,
    source_challenge_id           UUID         NOT NULL,
    source_version                INTEGER,
    source_author_id              UUID,
    status                        VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    destination_content_id        VARCHAR(500),
    retry_count                   INTEGER      NOT NULL DEFAULT 0,
    next_retry_at                 TIMESTAMP,
    last_error                    VARCHAR(500),
    version                       INTEGER      NOT NULL DEFAULT 0,
    created_at                    TIMESTAMP    NOT NULL DEFAULT now(),
    updated_at                    TIMESTAMP
);

ALTER TABLE challenge_copy_operation
    DROP CONSTRAINT IF EXISTS chk_copy_operation_status;
ALTER TABLE challenge_copy_operation
    ADD CONSTRAINT chk_copy_operation_status
    CHECK (status IN ('PENDING', 'COMPLETED', 'FAILED'));

-- Same external key from the same requester of the same organization recovers
-- the same operation.
CREATE UNIQUE INDEX IF NOT EXISTS uq_copy_operation_requester_key
    ON challenge_copy_operation (organization_id, requester_id, idempotency_key);

-- Recovery sweep: pending operations whose backoff already elapsed.
CREATE INDEX IF NOT EXISTS idx_copy_operation_recovery
    ON challenge_copy_operation (status, next_retry_at);

-- A3-A reuse lookup: the completed copy of an origin into a destination cohort.
CREATE INDEX IF NOT EXISTS idx_copy_operation_completed_pair
    ON challenge_copy_operation (source_challenge_id, destination_course_cohort_id)
    WHERE status = 'COMPLETED';
