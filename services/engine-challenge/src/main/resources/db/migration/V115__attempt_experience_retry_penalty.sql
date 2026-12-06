-- Retry XP penalty modifiers (plan xp-retry-penalty-engine, D9). Existing rows keep NULL in the new columns.
ALTER TABLE attempt_experience_modifier
    ADD COLUMN occurrences INTEGER,
    ADD COLUMN penalty_percent INTEGER,
    ADD COLUMN capped BOOLEAN;

ALTER TABLE attempt_experience_modifier
    DROP CONSTRAINT chk_attempt_experience_modifier_type,
    DROP CONSTRAINT chk_attempt_experience_modifier_shape;

ALTER TABLE attempt_experience_modifier
    ADD CONSTRAINT chk_attempt_experience_modifier_type CHECK (type IN (
        'AI_ADJUSTMENT', 'CAP', 'ITEM_XP_BOOST', 'ITEM_COINS_BOOST',
        'DAILY_STREAK_BOOST', 'CHALLENGE_STREAK_BOOST', 'DAILY_GOAL', 'DAILY_STREAK', 'CHALLENGE_STREAK',
        'RETRY_PENALTY', 'LIFE_LOSS_PENALTY', 'RECOVERY_PENALTY')),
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
     OR (type IN ('RETRY_PENALTY', 'LIFE_LOSS_PENALTY', 'RECOVERY_PENALTY')
            AND bonus_xp <= 0 AND occurrences > 0 AND penalty_percent BETWEEN 0 AND 100 AND capped IS NOT NULL
            AND ai_usage_score IS NULL AND effect IS NULL AND multiplier IS NULL
            AND streak_length IS NULL AND bonus_coins IS NULL AND boost_percent IS NULL)
    ),
    ADD CONSTRAINT chk_attempt_experience_modifier_penalty_fields CHECK (
        type IN ('RETRY_PENALTY', 'LIFE_LOSS_PENALTY', 'RECOVERY_PENALTY')
        OR (occurrences IS NULL AND penalty_percent IS NULL AND capped IS NULL));
