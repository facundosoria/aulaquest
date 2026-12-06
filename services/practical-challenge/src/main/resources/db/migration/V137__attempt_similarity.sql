-- Similarity between submissions of the same challenge variant (winnowing over normalized tokens).
-- Computed after an attempt freezes, by a background job; a read never computes anything.
-- Every table carries its organization, taken from the persisted attempt, never a default.

-- Work queue: one row per frozen attempt, so a retry never duplicates results.
CREATE TABLE attempt_similarity_jobs (
    attempt_id        varchar(36)  PRIMARY KEY REFERENCES attempts (attempt_id),
    organization_id   uuid         NOT NULL,
    challenge_id      varchar(255) NOT NULL,
    variant_id        varchar(36)  NOT NULL,
    status            varchar(16)  NOT NULL,
    tries             integer      NOT NULL,
    created_at        timestamptz  NOT NULL,
    next_attempt_at   timestamptz  NOT NULL,
    claimed_at        timestamptz,
    completed_at      timestamptz,
    last_error        varchar(64),
    CONSTRAINT ck_attempt_similarity_jobs_status
        CHECK (status IN ('PENDING', 'CLAIMED', 'DONE', 'SKIPPED', 'FAILED'))
);
CREATE INDEX idx_attempt_similarity_jobs_queue ON attempt_similarity_jobs (status, next_attempt_at);
CREATE INDEX idx_attempt_similarity_jobs_variant ON attempt_similarity_jobs (organization_id, variant_id, status);

-- The fingerprint set of each attempt, so a new submission never re-reads the others from Git.
CREATE TABLE attempt_similarity_fingerprints (
    attempt_id        varchar(36)  NOT NULL REFERENCES attempts (attempt_id),
    algorithm_version varchar(32)  NOT NULL,
    organization_id   uuid         NOT NULL,
    challenge_id      varchar(255) NOT NULL,
    variant_id        varchar(36)  NOT NULL,
    effective_tokens  integer      NOT NULL,
    fingerprints      text         NOT NULL,
    computed_at       timestamptz  NOT NULL,
    PRIMARY KEY (attempt_id, algorithm_version)
);
CREATE INDEX idx_attempt_similarity_fp_variant
    ON attempt_similarity_fingerprints (organization_id, variant_id, algorithm_version);

CREATE TABLE attempt_similarity_pairs (
    organization_id   uuid          NOT NULL,
    challenge_id      varchar(255)  NOT NULL,
    variant_id        varchar(36)   NOT NULL,
    attempt_a_id      varchar(36)   NOT NULL REFERENCES attempts (attempt_id),
    attempt_b_id      varchar(36)   NOT NULL REFERENCES attempts (attempt_id),
    score             numeric(5, 4) NOT NULL,
    matched_fragments jsonb         NOT NULL,
    algorithm_version varchar(32)   NOT NULL,
    computed_at       timestamptz   NOT NULL,
    PRIMARY KEY (attempt_a_id, attempt_b_id, algorithm_version),
    CONSTRAINT ck_attempt_similarity_pairs_order CHECK (attempt_a_id < attempt_b_id),
    CONSTRAINT ck_attempt_similarity_pairs_score CHECK (score >= 0 AND score <= 1)
);
CREATE INDEX idx_attempt_similarity_pairs_b ON attempt_similarity_pairs (attempt_b_id, algorithm_version);
CREATE INDEX idx_attempt_similarity_pairs_org ON attempt_similarity_pairs (organization_id, variant_id);
