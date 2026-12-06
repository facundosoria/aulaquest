-- Teacher marketplace: sharing availability on challenge and copy operations.
-- Existing rows keep NULL sharing columns, so nothing is shared automatically.
-- Column conventions follow the schema README: UUID identities, snake_case,
-- TIMESTAMP without zone, no physical cascades, no boolean shadowing sharing_id.
ALTER TABLE challenge
    ADD COLUMN sharing_id UUID,
    ADD COLUMN shared_at TIMESTAMP,
    ADD COLUMN shared_version_id UUID REFERENCES challenge_version (id),
    ADD COLUMN shared_content_id VARCHAR(36),
    ADD COLUMN shared_content_revision VARCHAR(100),
    ADD COLUMN source_challenge_id UUID REFERENCES challenge (id),
    ADD COLUMN source_version INTEGER;

-- Withdrawing a publication clears its instant: both columns are either set or NULL.
ALTER TABLE challenge
    ADD CONSTRAINT chk_challenge_sharing_instant
    CHECK ((sharing_id IS NULL) = (shared_at IS NULL));

-- Active marketplace listings, newest publications first, archived excluded.
CREATE INDEX idx_challenge_active_sharing
    ON challenge (shared_at DESC, id DESC)
    WHERE sharing_id IS NOT NULL AND archived_at IS NULL;

-- Copy operation journal: one row per accepted copy request. The destination
-- definition snapshot is serialized TEXT with the motor model, like outbox payloads.
CREATE TABLE challenge_copy_operation (
    id                        UUID         PRIMARY KEY,
    idempotency_key           VARCHAR(100) NOT NULL,
    requester_id              UUID         NOT NULL,
    destination_challenge_id  UUID         NOT NULL UNIQUE REFERENCES challenge (id),
    source_challenge_id       UUID         NOT NULL,
    source_version            INTEGER,
    source_sharing_id         UUID,
    source_content_id         VARCHAR(36),
    source_content_revision   VARCHAR(100),
    destination_definition    TEXT         NOT NULL,
    status                    VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    destination_content_id    VARCHAR(36),
    retry_count               INTEGER      NOT NULL DEFAULT 0,
    next_retry_at             TIMESTAMP,
    last_error                VARCHAR(500),
    version                   INTEGER      NOT NULL DEFAULT 0,
    created_at                TIMESTAMP    NOT NULL DEFAULT now(),
    updated_at                TIMESTAMP
);

ALTER TABLE challenge_copy_operation
    ADD CONSTRAINT chk_copy_operation_status
    CHECK (status IN ('PENDING', 'COMPLETED', 'FAILED'));

-- Same external key from the same professor recovers the same operation.
CREATE UNIQUE INDEX uq_copy_operation_requester_key
    ON challenge_copy_operation (requester_id, idempotency_key);

-- Recovery sweep: pending operations whose backoff already elapsed.
CREATE INDEX idx_copy_operation_recovery
    ON challenge_copy_operation (status, next_retry_at);
