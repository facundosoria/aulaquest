-- tpi-market#352: keep challenge scope separate from exam eligibility.
ALTER TABLE course_catalog_offers
    ADD COLUMN usable_in_exams BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE item_base_templates
    ADD COLUMN default_usable_in_exams BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE auctions
    ADD COLUMN item_usable_in_exams BOOLEAN DEFAULT TRUE;
ALTER TABLE chest_rewards
    ADD COLUMN item_usable_in_exams BOOLEAN DEFAULT TRUE;
ALTER TABLE chest_order_draws
    ADD COLUMN item_usable_in_exams BOOLEAN DEFAULT TRUE;

-- Only shields carry eligibility: drafts and coin prizes have no embedded item snapshot, and a boost
-- lot resolved from a template stores none. Hibernate inserts an explicit NULL, so the column is nullable.
UPDATE auctions SET item_usable_in_exams = NULL WHERE item_type IS NULL;
UPDATE chest_rewards SET item_usable_in_exams = NULL WHERE item_type IS NULL;
UPDATE chest_order_draws SET item_usable_in_exams = NULL WHERE item_type IS NULL;

-- Retire legacy offers/templates; normalize frozen snapshots so old enum values cannot be read.
UPDATE course_catalog_offers SET active = FALSE, deleted = TRUE, usable_in_exams = FALSE,
    applicable_challenges = 'ALL'
WHERE applicable_challenges = 'NO_EXAMS';
UPDATE item_base_templates SET active = FALSE, deleted = TRUE, default_usable_in_exams = FALSE,
    default_applicable_challenges = 'ALL'
WHERE default_applicable_challenges = 'NO_EXAMS';
UPDATE auctions SET item_usable_in_exams = FALSE, item_applicable_challenges = 'ALL'
WHERE item_applicable_challenges = 'NO_EXAMS';
UPDATE chest_rewards SET item_usable_in_exams = FALSE, item_applicable_challenges = 'ALL'
WHERE item_applicable_challenges = 'NO_EXAMS';
UPDATE chest_order_draws SET item_usable_in_exams = FALSE, item_applicable_challenges = 'ALL'
WHERE item_applicable_challenges = 'NO_EXAMS';

-- Goals keep their shield mechanics as JSON text: NO_EXAMS becomes ALL without exam use, and a shield
-- stored before the flag existed gets the same TRUE that offers, templates and auctions got from the column default.
UPDATE goal SET item_configuration = (
    CASE WHEN item_configuration::jsonb ->> 'applicable_challenges' = 'NO_EXAMS'
        THEN jsonb_set(jsonb_set(item_configuration::jsonb, '{applicable_challenges}', '"ALL"'),
            '{usable_in_exams}', 'false')
        ELSE jsonb_set(item_configuration::jsonb, '{usable_in_exams}', 'true')
    END)::text
WHERE item_type = 'SHIELD' AND item_configuration IS NOT NULL
    AND (item_configuration::jsonb ->> 'applicable_challenges' = 'NO_EXAMS'
        OR item_configuration::jsonb -> 'usable_in_exams' IS NULL);

ALTER TABLE course_catalog_offers DROP CONSTRAINT course_catalog_offers_applicable_challenges_check;
ALTER TABLE course_catalog_offers ADD CONSTRAINT course_catalog_offers_applicable_challenges_check
    CHECK (applicable_challenges IN ('ALL', 'THEORETICAL_ONLY', 'PRACTICAL_ONLY'));
ALTER TABLE item_base_templates DROP CONSTRAINT item_base_templates_default_applicable_challenges_check;
ALTER TABLE item_base_templates ADD CONSTRAINT item_base_templates_default_applicable_challenges_check
    CHECK (default_applicable_challenges IN ('ALL', 'THEORETICAL_ONLY', 'PRACTICAL_ONLY'));
ALTER TABLE auctions DROP CONSTRAINT auctions_item_applicable_challenges_check;
ALTER TABLE auctions ADD CONSTRAINT auctions_item_applicable_challenges_check
    CHECK (item_applicable_challenges IN ('ALL', 'THEORETICAL_ONLY', 'PRACTICAL_ONLY'));
ALTER TABLE chest_rewards DROP CONSTRAINT chk_chest_reward_applicable_challenges;
ALTER TABLE chest_rewards ADD CONSTRAINT chk_chest_reward_applicable_challenges
    CHECK (item_applicable_challenges IN ('ALL', 'THEORETICAL_ONLY', 'PRACTICAL_ONLY'));
ALTER TABLE chest_order_draws DROP CONSTRAINT chk_chest_order_draw_applicable_challenges;
ALTER TABLE chest_order_draws ADD CONSTRAINT chk_chest_order_draw_applicable_challenges
    CHECK (item_applicable_challenges IS NULL OR item_applicable_challenges IN (
        'ALL', 'THEORETICAL_ONLY', 'PRACTICAL_ONLY'
    ));
