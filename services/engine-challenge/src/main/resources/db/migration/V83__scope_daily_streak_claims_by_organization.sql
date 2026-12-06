ALTER TABLE student_daily_streak_claim ADD COLUMN organization_id UUID;

UPDATE student_daily_streak_claim claim
SET organization_id = attempt.organization_id
FROM attempt
WHERE attempt.id = claim.attempt_id;

ALTER TABLE student_daily_streak_claim ALTER COLUMN organization_id SET NOT NULL;
ALTER TABLE student_daily_streak_claim DROP CONSTRAINT uq_daily_streak_claim;
ALTER TABLE student_daily_streak_claim ADD CONSTRAINT uq_daily_streak_claim
    UNIQUE (organization_id, course_cohort_id, user_id, claim_date);
