-- V15 dropped the course-wide unique attempt number and never restored it. The cohort retry
-- allowance needs one persisted NORMAL number per series even when a fast close leaves no
-- active attempt between the duplicate insert attempts of two openings.
-- Only NORMAL attempts take a numbered place in the series: RECOVERY and LLM attempts keep a
-- null attempt_number.
-- Exclude failed asynchronous provisioning from the uniqueness constraint so it does not fail on existing failed attempts.
CREATE UNIQUE INDEX IF NOT EXISTS uq_attempt_normal_series_number
    ON attempt (student_id, challenge_id, course_id, attempt_number)
    WHERE category = 'NORMAL'
      AND (counts_toward_budget IS DISTINCT FROM FALSE OR status <> 'FAILED');
