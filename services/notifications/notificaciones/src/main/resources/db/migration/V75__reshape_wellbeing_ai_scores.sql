-- Migration: V73__reshape_wellbeing_ai_scores.sql
-- Description: The LLM contract keys every evaluation by attempt (attempt_id), carries the course and
-- does not carry the challenge. The score table follows the real key and accepts evaluations that
-- produce no score (no usable tutor chat, retries exhausted): those stay out of the average.

ALTER TABLE wellbeing_ai_scores DROP CONSTRAINT wellbeing_ai_scores_pkey;
ALTER TABLE wellbeing_ai_scores DROP COLUMN challenge_id;
ALTER TABLE wellbeing_ai_scores RENAME COLUMN submission_id TO attempt_id;
ALTER TABLE wellbeing_ai_scores ALTER COLUMN attempt_id SET NOT NULL;
ALTER TABLE wellbeing_ai_scores ADD CONSTRAINT wellbeing_ai_scores_pkey
    PRIMARY KEY (student_id, course_id, attempt_id);

ALTER TABLE wellbeing_ai_scores DROP CONSTRAINT ck_wellbeing_ai_scores_status;
ALTER TABLE wellbeing_ai_scores ADD CONSTRAINT ck_wellbeing_ai_scores_status
    CHECK (status IN ('EMITTED', 'PENDING', 'MODIFIED', 'NOT_EVALUATED'));
