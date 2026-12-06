-- US #12002 T01 (Task #12005; DEC-031, DEC-032, DEC-035): chests and their prizes,
-- phase 1 (item prizes only). Additive only; no existing table changes.
CREATE TABLE chests (
    id                 BIGSERIAL PRIMARY KEY,
    course_id          VARCHAR(100)                   NOT NULL,
    created_by         VARCHAR(100)                   NOT NULL,
    name               VARCHAR(150)                   NOT NULL,
    description        VARCHAR(500),
    coin_price         INTEGER                        NOT NULL,
    status             VARCHAR(30)                    NOT NULL,
    weight_common      INTEGER                        NOT NULL DEFAULT 60,
    weight_rare        INTEGER                        NOT NULL DEFAULT 25,
    weight_epic        INTEGER                        NOT NULL DEFAULT 12,
    weight_legendary   INTEGER                        NOT NULL DEFAULT 3,
    show_probabilities BOOLEAN                        NOT NULL DEFAULT TRUE,
    max_per_student    INTEGER,
    limit_period       VARCHAR(30),
    deleted            BOOLEAN                        NOT NULL DEFAULT FALSE,
    version            BIGINT                         NOT NULL DEFAULT 0,
    created_at         TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    updated_at         TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT chk_chest_coin_price_positive CHECK (coin_price > 0),
    CONSTRAINT chk_chest_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'DEACTIVATED')),
    CONSTRAINT chk_chest_weights_non_negative CHECK (
        weight_common >= 0 AND weight_rare >= 0 AND weight_epic >= 0 AND weight_legendary >= 0
    ),
    CONSTRAINT chk_chest_limit_period CHECK (limit_period IN ('DAY', 'WEEK', 'COHORT')),
    CONSTRAINT chk_chest_max_per_student_positive CHECK (max_per_student > 0),
    -- A per-student limit needs its period, and a period without a limit means nothing.
    CONSTRAINT chk_chest_limit_pair CHECK ((max_per_student IS NULL) = (limit_period IS NULL))
);

CREATE INDEX idx_chest_course_status ON chests (course_id, status, deleted);

-- reward_kind admits only ITEM in phase 1; phase 2 (DEC-035 H6) widens the CHECK
-- and adds the amount of coins or XP. The item_* columns mirror AuctionItemSnapshot.
CREATE TABLE chest_rewards (
    id                         BIGSERIAL PRIMARY KEY,
    chest_id                   BIGINT                         NOT NULL,
    reward_kind                VARCHAR(30)                    NOT NULL,
    rarity                     VARCHAR(30)                    NOT NULL,
    position                   INTEGER                        NOT NULL,
    source_offer_id            BIGINT,
    item_value                 INTEGER,
    item_template_id           VARCHAR(50),
    item_name                  VARCHAR(150),
    item_description           VARCHAR(500),
    item_type                  VARCHAR(30),
    item_charges               INTEGER,
    item_applicable_challenges VARCHAR(30),
    item_multiplier            NUMERIC(4, 2),
    item_boost_mode            VARCHAR(20),
    item_duration_minutes      INTEGER,
    item_attempts              INTEGER,
    item_consumption_rule      VARCHAR(30),
    item_lives_granted         INTEGER,
    deleted                    BOOLEAN                        NOT NULL DEFAULT FALSE,
    created_at                 TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    updated_at                 TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT fk_chest_reward_chest FOREIGN KEY (chest_id) REFERENCES chests (id),
    CONSTRAINT chk_chest_reward_kind CHECK (reward_kind IN ('ITEM')),
    CONSTRAINT chk_chest_reward_rarity CHECK (rarity IN ('COMMON', 'RARE', 'EPIC', 'LEGENDARY')),
    CONSTRAINT chk_chest_reward_position CHECK (position >= 0),
    CONSTRAINT chk_chest_reward_item_value CHECK (item_value >= 0),
    CONSTRAINT chk_chest_reward_item_complete CHECK (
        reward_kind <> 'ITEM'
        OR (item_type IS NOT NULL AND item_name IS NOT NULL AND item_value IS NOT NULL)
    ),
    CONSTRAINT chk_chest_reward_item_type CHECK (item_type IN ('SHIELD', 'BOOST_XP', 'BOOST_COINS', 'LIFE')),
    CONSTRAINT chk_chest_reward_applicable_challenges CHECK (item_applicable_challenges IN (
        'ALL', 'THEORETICAL_ONLY', 'PRACTICAL_ONLY', 'NO_EXAMS'
    )),
    CONSTRAINT chk_chest_reward_boost_mode CHECK (item_boost_mode IN ('TTL', 'PER_EXAM')),
    CONSTRAINT chk_chest_reward_consumption_rule CHECK (item_consumption_rule IN (
        'ALWAYS_CONSUME', 'CONSUME_ON_PASS_ONLY'
    ))
);

CREATE INDEX idx_chest_reward_chest ON chest_rewards (chest_id, deleted, position);
