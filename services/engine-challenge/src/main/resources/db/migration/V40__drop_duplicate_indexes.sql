-- Each index below duplicates the index PostgreSQL already keeps for a unique
-- constraint over the same columns, in the same order. Every insert and update
-- maintained two identical b-trees; lookups keep using the constraint's index.

-- challenge_progress (student_id, challenge_id, course_id):
-- served by uq_challenge_progress_student_challenge_course (V11).
DROP INDEX IF EXISTS idx_challenge_progress_student_challenge_course;

-- attempt_result (attempt_id): served by uq_attempt_result_attempt_id (V10).
DROP INDEX IF EXISTS idx_attempt_result_attempt_id;
