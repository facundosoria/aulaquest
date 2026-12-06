-- V55 review marks of an attempt (teacher judgment on the recorded evidence).
--
-- A mark is NOT a machine signal: the professor writes it, signs it and can only move it
-- through the documented states. The signals of CON-501 stay REVIEW and never become a
-- verdict on their own; this table records the human decision that a signal cannot take.
--
-- The mark never touches the attempt score: it carries no grade, and no write here updates
-- attempts, corrections or submissions.

CREATE TABLE attempt_review_marks (
    mark_id            uuid PRIMARY KEY,
    attempt_id         varchar(36) NOT NULL,
    motive             varchar(32) NOT NULL CHECK (motive IN (
                           'EXTERNAL_COPY', 'UNDECLARED_AI_USE', 'IMPERSONATION',
                           'INCOMPLETE_EVIDENCE', 'OTHER')),
    severity           varchar(16) NOT NULL CHECK (severity IN ('OBSERVATION', 'SUSPICION', 'SERIOUS')),
    state              varchar(16) NOT NULL CHECK (state IN ('OPEN', 'CONFIRMED', 'DISMISSED', 'APPEALED')),
    rationale          varchar(2000) NOT NULL,
    evidence_event_ids uuid[] NOT NULL DEFAULT '{}',
    created_by         varchar(64) NOT NULL,
    created_at         timestamptz NOT NULL,
    confirmed_at       timestamptz,
    updated_at         timestamptz NOT NULL
);

CREATE INDEX ix_attempt_review_marks_attempt
    ON attempt_review_marks (attempt_id, created_at DESC);

-- Append-only trail of every state transition, so a mark can always be explained.
CREATE TABLE attempt_review_mark_events (
    event_id   bigint GENERATED ALWAYS AS IDENTITY,
    mark_id    uuid NOT NULL,
    from_state varchar(16),
    to_state   varchar(16) NOT NULL,
    actor_id   varchar(64) NOT NULL,
    note       varchar(500),
    occurred_at timestamptz NOT NULL,
    CONSTRAINT pk_attempt_review_mark_events PRIMARY KEY (event_id),
    CONSTRAINT fk_attempt_review_mark_events_mark FOREIGN KEY (mark_id)
        REFERENCES attempt_review_marks (mark_id)
);

CREATE INDEX ix_attempt_review_mark_events_mark
    ON attempt_review_mark_events (mark_id, occurred_at);

CREATE TRIGGER attempt_review_mark_events_immutable
    BEFORE UPDATE OR DELETE ON attempt_review_mark_events
    FOR EACH ROW EXECUTE FUNCTION reject_assessment_evidence_mutation();
