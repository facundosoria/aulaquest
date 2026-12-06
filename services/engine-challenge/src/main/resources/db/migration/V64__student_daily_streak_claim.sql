-- G09-HU46: one daily-streak claim per attempt and per student, course cohort
-- and day. The claim holds the awarded bonus snapshot so an exact replay can
-- return it even after the cohort settings change. Course cohorts and users
-- remain owned by external services, so no foreign key is declared for them.
-- user_id intentionally keeps the platform name of the student identifier (the
-- id_user carried by closure events); it is not a local attempt foreign key.
CREATE TABLE student_daily_streak_claim (
    id               UUID PRIMARY KEY,
    course_cohort_id UUID        NOT NULL,
    user_id          UUID        NOT NULL,
    claim_date       DATE        NOT NULL,
    attempt_id       UUID        NOT NULL REFERENCES attempt (id),
    bonus_xp         INTEGER     NOT NULL,
    bonus_coins      INTEGER     NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_daily_streak_claim UNIQUE (course_cohort_id, user_id, claim_date),
    CONSTRAINT uq_daily_streak_claim_attempt UNIQUE (attempt_id),
    CONSTRAINT ck_daily_streak_claim_bonus_xp CHECK (bonus_xp >= 0),
    CONSTRAINT ck_daily_streak_claim_bonus_coins CHECK (bonus_coins >= 0)
);
