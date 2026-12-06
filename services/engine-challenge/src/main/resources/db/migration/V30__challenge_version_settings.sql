-- G09-HU37: configurable behavior of each challenge version.
-- Every column is nullable: rows written before this migration keep NULL and
-- the engine reads NULL as the default that reproduces the previous behavior.
-- The options are versioned like the rest of the definition, so they live on
-- challenge_version and each published edit writes a new row.
ALTER TABLE challenge_version
    ADD COLUMN opens_at TIMESTAMP WITH TIME ZONE NULL,
    ADD COLUMN closes_at TIMESTAMP WITH TIME ZONE NULL,
    ADD COLUMN late_policy VARCHAR(30) NULL,
    ADD COLUMN late_penalty_percent INTEGER NULL,
    ADD COLUMN time_limit_minutes INTEGER NULL,
    ADD COLUMN on_time_limit VARCHAR(20) NULL,
    ADD COLUMN cooldown_minutes INTEGER NULL,
    ADD COLUMN grading_mode VARCHAR(20) NULL,
    ADD COLUMN max_score INTEGER NULL,
    ADD COLUMN threshold_inclusive BOOLEAN NULL,
    ADD COLUMN score_rounding VARCHAR(20) NULL,
    ADD COLUMN counted_attempt VARCHAR(20) NULL,
    ADD COLUMN retry_penalty_percent INTEGER NULL,
    ADD COLUMN coins INTEGER NULL,
    ADD COLUMN xp_multiplier NUMERIC(4, 2) NULL,
    ADD COLUMN quality_variation_enabled BOOLEAN NULL,
    ADD COLUMN ai_adjustment_enabled BOOLEAN NULL,
    ADD COLUMN items_allowed BOOLEAN NULL,
    ADD COLUMN allowed_item_effects VARCHAR(500) NULL,
    ADD COLUMN max_items_per_attempt INTEGER NULL,
    ADD COLUMN life_at_stake_policy VARCHAR(20) NULL,
    ADD COLUMN recovery_allowed BOOLEAN NULL,
    ADD COLUMN llm_allowed BOOLEAN NULL,
    ADD COLUMN llm_complexity VARCHAR(40) NULL,
    ADD COLUMN visible_before_open BOOLEAN NULL,
    ADD COLUMN results_visibility VARCHAR(20) NULL;

-- The changed-field list can now name every option at once.
ALTER TABLE challenge_version
    ALTER COLUMN changed_fields TYPE VARCHAR(1000);
