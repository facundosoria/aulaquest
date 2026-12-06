-- Scope attempts and progress projections to their course or cohort.
ALTER TABLE challenge_progress
    DROP CONSTRAINT uq_challenge_progress_student_challenge;

ALTER TABLE challenge_progress
    ADD CONSTRAINT uq_challenge_progress_student_challenge_course
    UNIQUE (student_id, challenge_id, course_id);

DROP INDEX idx_challenge_progress_student_challenge;
CREATE INDEX idx_challenge_progress_student_challenge_course
    ON challenge_progress (student_id, challenge_id, course_id);

ALTER TABLE attempt ALTER COLUMN active_attempt_key TYPE VARCHAR(110);

UPDATE attempt
SET active_attempt_key = student_id::text || ':' || challenge_id::text || ':' || course_cohort_id::text
WHERE status = 'STARTED';

CREATE INDEX idx_attempt_student_challenge_course
    ON attempt (student_id, challenge_id, course_cohort_id);

ALTER TABLE attempt
    ADD CONSTRAINT uq_attempt_number_per_course
    UNIQUE (student_id, challenge_id, course_cohort_id, attempt_number);
