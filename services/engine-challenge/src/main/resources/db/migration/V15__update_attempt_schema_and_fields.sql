-- Update attempt schema: rename course_cohort_id to course_id, add category,
-- is_late, is_mandatory, make authorization_ref and attempt_number nullable,
-- drop uq_attempt_number_per_course, and add reward/item columns.

-- 1. Rename course_cohort_id to course_id
ALTER TABLE attempt RENAME COLUMN course_cohort_id TO course_id;

-- 2. Add challenge category (NORMAL, RECOVERY, LLM)
ALTER TABLE attempt ADD COLUMN category VARCHAR(30) NOT NULL DEFAULT 'NORMAL';

-- 3. Add late and mandatory attempt flags
ALTER TABLE attempt ADD COLUMN is_late BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE attempt ADD COLUMN is_mandatory BOOLEAN NOT NULL DEFAULT FALSE;

-- 4. Allow nulls for authorization_ref (Roadmap no longer returns an authorizationRef)
ALTER TABLE attempt ALTER COLUMN authorization_ref DROP NOT NULL;

-- 5. Allow nulls for attempt_number (RECOVERY and LLM attempts do not count towards challenge retries)
ALTER TABLE attempt ALTER COLUMN attempt_number DROP NOT NULL;

-- 6. Drop unique constraint on attempt_number per course
ALTER TABLE attempt DROP CONSTRAINT IF EXISTS uq_attempt_number_per_course;

-- 7. Add reward and used items columns for completion and annulment support
ALTER TABLE attempt ADD COLUMN coins NUMERIC(10, 2);
ALTER TABLE attempt ADD COLUMN experience INTEGER;
ALTER TABLE attempt ADD COLUMN used_items TEXT;

-- 8. Index for counting normal attempts by student, challenge, course and category
CREATE INDEX idx_attempt_student_challenge_course_category
    ON attempt (student_id, challenge_id, course_id, category);
