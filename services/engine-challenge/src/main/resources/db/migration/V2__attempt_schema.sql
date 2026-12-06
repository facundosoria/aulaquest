-- G09-HU01: attempt and correction result.
-- Composite index on student_id and challenge_id. This is the filter used by
-- progress queries in G09-HU10.

CREATE TABLE attempt (
    id                   UUID          PRIMARY KEY,
    student_id           UUID          NOT NULL,
    challenge_id         UUID          NOT NULL REFERENCES challenge (id),
    challenge_version_id UUID          NOT NULL REFERENCES challenge_version (id),
    course_cohort_id     UUID          NOT NULL,
    attempt_number       INTEGER       NOT NULL,
    status               VARCHAR(30)   NOT NULL,
    authorization_ref    VARCHAR(255)  NOT NULL,
    started_at           TIMESTAMP     NOT NULL DEFAULT now(),
    submitted_at         TIMESTAMP,
    completed_at         TIMESTAMP,
    created_by           UUID          NOT NULL,
    created_at           TIMESTAMP     NOT NULL DEFAULT now(),
    updated_at           TIMESTAMP,
    deleted_at           TIMESTAMP
);

CREATE INDEX idx_attempt_student_challenge ON attempt (student_id, challenge_id);
CREATE INDEX idx_attempt_challenge_version_id ON attempt (challenge_version_id);
CREATE INDEX idx_attempt_created_by ON attempt (created_by);

CREATE TABLE attempt_result (
    id                   UUID          PRIMARY KEY,
    attempt_id           UUID          NOT NULL REFERENCES attempt (id),
    status               VARCHAR(30)   NOT NULL,
    score                NUMERIC(5,2),
    evaluation_reference VARCHAR(255),
    idempotency_key      VARCHAR(255)  NOT NULL,
    evaluated_at          TIMESTAMP,
    created_by           UUID          NOT NULL,
    created_at           TIMESTAMP     NOT NULL DEFAULT now(),
    updated_at           TIMESTAMP,
    deleted_at           TIMESTAMP,
    CONSTRAINT uq_attempt_result_idempotency_key UNIQUE (idempotency_key)
);

CREATE INDEX idx_attempt_result_attempt_id ON attempt_result (attempt_id);
CREATE INDEX idx_attempt_result_created_by ON attempt_result (created_by);
