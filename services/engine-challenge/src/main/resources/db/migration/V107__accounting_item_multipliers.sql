-- Preserve Accounting's per-instance reward factors without inventing values for historical attempts.
ALTER TABLE attempt ADD COLUMN reserved_item_snapshot JSON;

-- The contract allows 9999.99 on a base award of up to 100000 coins, so the stored amount needs
-- 11 integer digits. Align these two tables with the 12,2 coin columns the result publication
-- and the reward modifiers already use.
ALTER TABLE attempt ALTER COLUMN coins TYPE NUMERIC(12,2);
ALTER TABLE attempt_grade_revision ALTER COLUMN previous_coins TYPE NUMERIC(12,2);
ALTER TABLE attempt_grade_revision ALTER COLUMN proposed_coins TYPE NUMERIC(12,2);

-- Coin boosts can grant fractional coins; existing integer streak bonuses retain their values.
ALTER TABLE attempt_experience_modifier ALTER COLUMN bonus_coins TYPE NUMERIC(12,2);
ALTER TABLE attempt_experience_modifier
    DROP CONSTRAINT chk_attempt_experience_modifier_type,
    DROP CONSTRAINT chk_attempt_experience_modifier_shape;

ALTER TABLE attempt_experience_modifier
    ADD CONSTRAINT chk_attempt_experience_modifier_type CHECK (type IN (
        'AI_ADJUSTMENT', 'CAP', 'ITEM_XP_BOOST', 'ITEM_COINS_BOOST',
        'DAILY_STREAK_BOOST', 'CHALLENGE_STREAK_BOOST', 'DAILY_GOAL', 'DAILY_STREAK', 'CHALLENGE_STREAK')),
    ADD CONSTRAINT chk_attempt_experience_modifier_shape CHECK (
        (type = 'AI_ADJUSTMENT' AND ai_usage_score IS NOT NULL AND effect IS NULL AND multiplier IS NULL
            AND streak_length IS NULL AND bonus_coins IS NULL AND boost_percent IS NULL)
     OR (type = 'CAP' AND ai_usage_score IS NULL AND effect IS NULL AND multiplier IS NULL
            AND streak_length IS NULL AND bonus_coins IS NULL AND boost_percent IS NULL)
     OR (type = 'ITEM_XP_BOOST' AND effect IS NOT NULL AND multiplier IS NOT NULL AND ai_usage_score IS NULL
            AND streak_length IS NULL AND bonus_coins IS NULL AND boost_percent IS NULL)
     OR (type = 'ITEM_COINS_BOOST' AND effect IS NOT NULL AND multiplier IS NOT NULL AND ai_usage_score IS NULL
            AND bonus_xp = 0 AND bonus_coins IS NOT NULL AND streak_length IS NULL AND boost_percent IS NULL)
     OR (type IN ('DAILY_STREAK_BOOST', 'CHALLENGE_STREAK_BOOST')
            AND boost_percent IS NOT NULL AND streak_length IS NOT NULL
            AND ai_usage_score IS NULL AND effect IS NULL AND multiplier IS NULL AND bonus_coins IS NULL)
     OR (type IN ('DAILY_GOAL', 'DAILY_STREAK', 'CHALLENGE_STREAK')
            AND streak_length IS NOT NULL AND bonus_coins IS NOT NULL
            AND ai_usage_score IS NULL AND effect IS NULL AND multiplier IS NULL AND boost_percent IS NULL)
    );
