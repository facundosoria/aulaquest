-- The retry penalty is a course policy, not a challenge version option (D8, retires HU41).
-- Existing versions keep their scores: retries no longer discount any stored value.
ALTER TABLE challenge_version DROP COLUMN IF EXISTS retry_penalty_percent;
