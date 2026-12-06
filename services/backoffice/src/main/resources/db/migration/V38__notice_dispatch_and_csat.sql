-- V38: Manual pedagogical notices to students and dispatch traceability.
-- Task S3-31 (Mateo). The notice dispatch is idempotent: the unique constraint
-- uq_notice_dispatch_idempotency avoids duplicate rows and duplicated Outbox events.

CREATE TABLE IF NOT EXISTS reporting.notice_dispatch (
    id              UUID         PRIMARY KEY,
    idempotency_key VARCHAR(200) NOT NULL,
    course_id       VARCHAR(64)  NOT NULL,
    student_id      UUID         NOT NULL,
    reason          VARCHAR(500) NOT NULL,
    requested_by    VARCHAR(64)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_notice_dispatch_idempotency UNIQUE (idempotency_key)
);

CREATE INDEX IF NOT EXISTS ix_notice_dispatch_course_student
    ON reporting.notice_dispatch (course_id, student_id);

COMMENT ON TABLE reporting.notice_dispatch IS
    'Manual pedagogical notices sent by a teacher or ADMIN to a cohort student (S3-31).';
