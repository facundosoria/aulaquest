-- =========================================================================
-- V30: Challenge outcomes of the cohort read model (fila 49, fase 3)
-- The risk rule (US-11), the teacher panel and the FAILURE_RATE alert count
-- challenges, not attempts: a challenge is approved once any attempt passes,
-- and failed only when its last allowed attempt fails (PRD RF-DES-07).
-- attempts, passed and failed keep counting attempts (the STUDENT_AT_HIGH_RISK
-- failedAttemptsRate and the CSV export read them); the challenge counters
-- are new columns fed by the outcome of each challenge.
-- =========================================================================

-- Settled challenges of each student; one that is still open has no row.
CREATE TABLE IF NOT EXISTS reporting.student_challenge_outcome (
    course_id     VARCHAR(64)  NOT NULL,
    student_id    VARCHAR(64)  NOT NULL,
    challenge_id  VARCHAR(64)  NOT NULL,
    status        VARCHAR(16)  NOT NULL,
    decided_at    TIMESTAMPTZ,

    CONSTRAINT pk_student_challenge_outcome PRIMARY KEY (course_id, student_id, challenge_id),
    CONSTRAINT ck_challenge_outcome_course_not_blank CHECK (btrim(course_id) <> ''),
    CONSTRAINT ck_challenge_outcome_student_not_blank CHECK (btrim(student_id) <> ''),
    CONSTRAINT ck_challenge_outcome_challenge_not_blank CHECK (btrim(challenge_id) <> ''),
    CONSTRAINT ck_challenge_outcome_course_not_scope_marker CHECK (course_id <> 'ALL'),
    CONSTRAINT ck_challenge_outcome_status CHECK (status IN ('APPROVED', 'FAILED'))
);
-- No index on course_id alone: the primary key starts with it.

-- Same policy as V20: a transaction sees only the course it sets in
-- app.current_course, or every course with ALL. FORCE covers the owner too.
ALTER TABLE reporting.student_challenge_outcome ENABLE ROW LEVEL SECURITY;
ALTER TABLE reporting.student_challenge_outcome FORCE ROW LEVEL SECURITY;
CREATE POLICY student_challenge_outcome_by_course ON reporting.student_challenge_outcome
    USING (current_setting('app.current_course', true) IN (course_id, 'ALL'))
    WITH CHECK (current_setting('app.current_course', true) IN (course_id, 'ALL'));

ALTER TABLE reporting.student_activity_summary
    ADD COLUMN IF NOT EXISTS challenges_passed INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS challenges_failed INT NOT NULL DEFAULT 0;

ALTER TABLE reporting.student_activity_summary
    ADD CONSTRAINT ck_student_activity_challenges_passed_non_negative CHECK (challenges_passed >= 0),
    ADD CONSTRAINT ck_student_activity_challenges_failed_non_negative CHECK (challenges_failed >= 0);

-- Reprocessing: the stored events are never purged, so the projector rebuilds
-- every counter from the first one under the new rule. The counters go back to
-- zero and the checkpoint to its V26 seed; the risk is recomputed once the
-- projection catches up. The summaries and the derived roster stay, and
-- last_activity_at is the same maximum after the replay.
-- The policy of V20 hides every row without app.current_course, even from the
-- owner, so the statements set the platform scope for this transaction first.
SELECT set_config('app.current_course', 'ALL', true);

-- student_challenge_outcome is derived data the replay rebuilds. If the table
-- already existed with rows (CREATE TABLE IF NOT EXISTS keeps them), a stored
-- APPROVED would stop the replay from counting that challenge again, and
-- challenges_passed would stay short. Emptying it keeps the replay exact.
DELETE FROM reporting.student_challenge_outcome;

UPDATE reporting.student_activity_summary
SET attempts = 0, passed = 0, failed = 0, challenges_passed = 0, challenges_failed = 0;

UPDATE reporting.projection_checkpoint
SET last_received_at = TIMESTAMPTZ '1970-01-01 00:00:00+00',
    last_event_row_id = '00000000-0000-0000-0000-000000000000',
    updated_at = now()
WHERE projector = 'cohort-read-model';
