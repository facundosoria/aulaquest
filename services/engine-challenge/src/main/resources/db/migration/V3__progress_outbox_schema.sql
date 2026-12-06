-- G09-HU01: progress and outbox.

CREATE TABLE challenge_progress (
    id                UUID          PRIMARY KEY,
    student_id        UUID          NOT NULL,
    challenge_id      UUID          NOT NULL REFERENCES challenge (id),
    course_id         UUID          NOT NULL,
    status            VARCHAR(30)   NOT NULL,
    attempts_used     INTEGER       NOT NULL DEFAULT 0,
    attempts_left     INTEGER       NOT NULL,
    created_by        UUID          NOT NULL,
    created_at        TIMESTAMP     NOT NULL DEFAULT now(),
    updated_at        TIMESTAMP,
    deleted_at        TIMESTAMP,
    CONSTRAINT uq_challenge_progress_student_challenge UNIQUE (student_id, challenge_id)
);

CREATE INDEX idx_challenge_progress_student_challenge ON challenge_progress (student_id, challenge_id);
CREATE INDEX idx_challenge_progress_course_id ON challenge_progress (course_id);
CREATE INDEX idx_challenge_progress_created_by ON challenge_progress (created_by);

CREATE TABLE outbox_event (
    id               UUID          PRIMARY KEY,
    aggregate_type   VARCHAR(60)   NOT NULL,
    aggregate_id     UUID          NOT NULL,
    event_type       VARCHAR(60)   NOT NULL,
    payload          TEXT          NOT NULL,
    status           VARCHAR(30)   NOT NULL,
    created_by       UUID          NOT NULL,
    created_at       TIMESTAMP     NOT NULL DEFAULT now(),
    updated_at       TIMESTAMP,
    published_at     TIMESTAMP,
    deleted_at       TIMESTAMP
);

CREATE INDEX idx_outbox_event_status ON outbox_event (status);
CREATE INDEX idx_outbox_event_aggregate ON outbox_event (aggregate_type, aggregate_id);
CREATE INDEX idx_outbox_event_created_by ON outbox_event (created_by);
