-- G09 dual streaks: per-attempt streak counters, the streak bonuses claimed by a student,
-- the streak data frozen in the experience breakdown, and the history index the streak
-- calculation reads. student_daily_streak_claim (V64) stays as history and is no longer written.
CREATE TABLE attempt_streak_snapshot (
    attempt_id               UUID         PRIMARY KEY REFERENCES attempt (id),
    daily_passed_count       INTEGER      NOT NULL,
    daily_streak_days        INTEGER      NOT NULL,
    challenge_streak_count   INTEGER      NOT NULL,
    daily_boost_percent      INTEGER      NOT NULL,
    challenge_boost_percent  INTEGER      NOT NULL,
    computed_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_attempt_streak_snapshot_counters CHECK (
        daily_passed_count >= 0 AND daily_streak_days >= 0 AND challenge_streak_count >= 0),
    CONSTRAINT ck_attempt_streak_snapshot_boosts CHECK (
        daily_boost_percent >= 0 AND challenge_boost_percent >= 0)
);

-- Course cohorts and users remain owned by external services, so no foreign key is declared
-- for them. claim_date is set only for the daily claim types.
CREATE TABLE student_streak_claim (
    id                UUID         PRIMARY KEY,
    course_cohort_id  UUID         NOT NULL,
    user_id           UUID         NOT NULL,
    attempt_id        UUID         NOT NULL REFERENCES attempt (id),
    type              VARCHAR(30)  NOT NULL,
    claim_date        DATE,
    streak_length     INTEGER      NOT NULL,
    bonus_xp          INTEGER      NOT NULL,
    bonus_coins       INTEGER      NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_student_streak_claim_attempt_type UNIQUE (attempt_id, type),
    CONSTRAINT ck_student_streak_claim_type
        CHECK (type IN ('DAILY_GOAL', 'DAILY_STREAK', 'CHALLENGE_STREAK')),
    CONSTRAINT ck_student_streak_claim_date CHECK (
        (type IN ('DAILY_GOAL', 'DAILY_STREAK') AND claim_date IS NOT NULL)
     OR (type = 'CHALLENGE_STREAK' AND claim_date IS NULL)),
    CONSTRAINT ck_student_streak_claim_length CHECK (streak_length >= 0),
    CONSTRAINT ck_student_streak_claim_bonus_xp CHECK (bonus_xp >= 0),
    CONSTRAINT ck_student_streak_claim_bonus_coins CHECK (bonus_coins >= 0)
);

CREATE UNIQUE INDEX uq_student_streak_claim_daily
    ON student_streak_claim (course_cohort_id, user_id, type, claim_date)
    WHERE type IN ('DAILY_GOAL', 'DAILY_STREAK');

ALTER TABLE attempt_experience_modifier
    ADD COLUMN streak_length INTEGER,
    ADD COLUMN bonus_coins   INTEGER,
    ADD COLUMN boost_percent INTEGER;

-- The breakdown now also freezes the streak boosts and the streak bonuses.
ALTER TABLE attempt_experience_modifier
    DROP CONSTRAINT chk_attempt_experience_modifier_type,
    DROP CONSTRAINT chk_attempt_experience_modifier_shape;

ALTER TABLE attempt_experience_modifier
    ADD CONSTRAINT chk_attempt_experience_modifier_type CHECK (type IN (
        'AI_ADJUSTMENT', 'CAP', 'ITEM_XP_BOOST', 'DAILY_STREAK_BOOST', 'CHALLENGE_STREAK_BOOST',
        'DAILY_GOAL', 'DAILY_STREAK', 'CHALLENGE_STREAK')),
    ADD CONSTRAINT chk_attempt_experience_modifier_shape CHECK (
        (type = 'AI_ADJUSTMENT' AND ai_usage_score IS NOT NULL AND effect IS NULL AND multiplier IS NULL
            AND streak_length IS NULL AND bonus_coins IS NULL AND boost_percent IS NULL)
     OR (type = 'CAP' AND ai_usage_score IS NULL AND effect IS NULL AND multiplier IS NULL
            AND streak_length IS NULL AND bonus_coins IS NULL AND boost_percent IS NULL)
     OR (type = 'ITEM_XP_BOOST' AND effect IS NOT NULL AND multiplier IS NOT NULL AND ai_usage_score IS NULL
            AND streak_length IS NULL AND bonus_coins IS NULL AND boost_percent IS NULL)
     OR (type IN ('DAILY_STREAK_BOOST', 'CHALLENGE_STREAK_BOOST')
            AND boost_percent IS NOT NULL AND streak_length IS NOT NULL
            AND ai_usage_score IS NULL AND effect IS NULL AND multiplier IS NULL AND bonus_coins IS NULL)
     OR (type IN ('DAILY_GOAL', 'DAILY_STREAK', 'CHALLENGE_STREAK')
            AND streak_length IS NOT NULL AND bonus_coins IS NOT NULL
            AND ai_usage_score IS NULL AND effect IS NULL AND multiplier IS NULL AND boost_percent IS NULL)
    ),
    ADD CONSTRAINT chk_attempt_experience_modifier_streak_values CHECK (
        (streak_length IS NULL OR streak_length >= 0)
        AND (bonus_coins IS NULL OR bonus_coins >= 0)
        AND (boost_percent IS NULL OR boost_percent >= 0));

CREATE INDEX idx_attempt_student_history
    ON attempt (course_id, student_id, submitted_at);
