-- Ensure the partial unique index excludes failed asynchronous provisioning attempts
-- that do not count toward the retry budget.
DROP INDEX IF EXISTS uq_attempt_normal_series_number;
CREATE UNIQUE INDEX uq_attempt_normal_series_number
    ON attempt (student_id, challenge_id, course_id, attempt_number)
    WHERE category = 'NORMAL'
      AND (counts_toward_budget IS DISTINCT FROM FALSE OR status <> 'FAILED');
