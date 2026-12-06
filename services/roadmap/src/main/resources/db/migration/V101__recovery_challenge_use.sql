-- One row per closed LIVES attempt, so a recovery node rotates the challenge it opens on
-- every attempt (approved, disapproved or aborted). The unique keys also make the Kafka
-- consumer idempotent: a redelivered closure or a re-closure of the same attempt never rotates
-- twice. used_at is the attempt closure time (result.completed_at), never the ingestion time:
-- it has no default on purpose, so an insert that forgets it fails instead of ordering the
-- rotation by when the event arrived.
CREATE TABLE recovery_challenge_use (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    event_id UUID NOT NULL,
    attempt_id UUID NOT NULL,
    student_id UUID NOT NULL,
    course_cohort_id UUID NOT NULL,
    node_id UUID NOT NULL,
    challenge_id UUID NOT NULL,
    used_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_recovery_challenge_use_event_id UNIQUE (event_id),
    CONSTRAINT uq_recovery_challenge_use_attempt_id UNIQUE (attempt_id)
);

CREATE INDEX idx_recovery_challenge_use_student_node
    ON recovery_challenge_use (organization_id, student_id, node_id, used_at DESC);
