-- US #12004 T01 (Task #12016; DEC-031, DEC-032): schema changes to support
-- chest purchase orders and save the drawn prize result.
-- 1. Alter orders table to discriminate order kinds and reference chests.
ALTER TABLE orders ADD COLUMN order_kind VARCHAR(30) NOT NULL DEFAULT 'DIRECT';
ALTER TABLE orders ADD COLUMN chest_id BIGINT;
ALTER TABLE orders ALTER COLUMN offer_id DROP NOT NULL;

ALTER TABLE orders ADD CONSTRAINT chk_orders_order_kind
    CHECK (order_kind IN ('DIRECT', 'CHEST'));

ALTER TABLE orders ADD CONSTRAINT fk_orders_chest
    FOREIGN KEY (chest_id) REFERENCES chests (id);

ALTER TABLE orders ADD CONSTRAINT chk_orders_kind_consistency
    CHECK (
        (order_kind = 'DIRECT' AND offer_id IS NOT NULL AND chest_id IS NULL)
        OR
        (order_kind = 'CHEST' AND chest_id IS NOT NULL)
    );

CREATE INDEX idx_orders_chest_student_limit
    ON orders (chest_id, student_id, status, deleted, created_at);

-- 2. Create chest_order_draws table to store frozen drawn item prize details.
CREATE TABLE chest_order_draws (
    id                         BIGSERIAL PRIMARY KEY,
    order_id                   BIGINT                         NOT NULL,
    chest_id                   BIGINT                         NOT NULL,
    reward_id                  BIGINT                         NOT NULL,
    chest_name                 VARCHAR(150)                   NOT NULL,
    reward_name                VARCHAR(150)                   NOT NULL,
    rarity                     VARCHAR(30)                    NOT NULL,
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
    created_at                 TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    updated_at                 TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT uk_chest_order_draw_order UNIQUE (order_id),
    CONSTRAINT fk_chest_order_draw_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE,
    CONSTRAINT fk_chest_order_draw_chest FOREIGN KEY (chest_id) REFERENCES chests (id),
    CONSTRAINT fk_chest_order_draw_reward FOREIGN KEY (reward_id) REFERENCES chest_rewards (id),
    CONSTRAINT chk_chest_order_draw_rarity CHECK (rarity IN ('COMMON', 'RARE', 'EPIC', 'LEGENDARY')),
    CONSTRAINT chk_chest_order_draw_item_type CHECK (item_type IS NULL OR item_type IN ('SHIELD', 'BOOST_XP', 'BOOST_COINS', 'LIFE')),
    CONSTRAINT chk_chest_order_draw_applicable_challenges CHECK (
        item_applicable_challenges IS NULL OR item_applicable_challenges IN (
            'ALL', 'THEORETICAL_ONLY', 'PRACTICAL_ONLY', 'NO_EXAMS'
        )
    ),
    CONSTRAINT chk_chest_order_draw_boost_mode CHECK (item_boost_mode IS NULL OR item_boost_mode IN ('TTL', 'PER_EXAM')),
    CONSTRAINT chk_chest_order_draw_consumption_rule CHECK (
        item_consumption_rule IS NULL OR item_consumption_rule IN (
            'ALWAYS_CONSUME', 'CONSUME_ON_PASS_ONLY'
        )
    )
);

CREATE INDEX idx_chest_order_draw_chest ON chest_order_draws (chest_id);
