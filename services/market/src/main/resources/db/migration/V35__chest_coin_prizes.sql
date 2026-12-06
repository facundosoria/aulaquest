-- Coins prizes in chests (DEC-031, DEC-034, DEC-035 H6). Additive: every stored prize and draw is an ITEM.
-- A COINS prize has no source offer nor item copy; its value (item_value) is its amount, so the suggested rarity
-- and the warnings use it as the price of an offer. The upper bound is ChestLimits.MAX_COIN_PRIZE.
ALTER TABLE chest_rewards DROP CONSTRAINT chk_chest_reward_kind;

ALTER TABLE chest_rewards
    ADD COLUMN coin_amount INTEGER;

ALTER TABLE chest_rewards
    ADD CONSTRAINT chk_chest_reward_kind CHECK (reward_kind IN ('ITEM', 'COINS')),
    ADD CONSTRAINT chk_chest_reward_item_without_coins CHECK (reward_kind <> 'ITEM' OR coin_amount IS NULL),
    ADD CONSTRAINT chk_chest_reward_coins_complete CHECK (
        reward_kind <> 'COINS'
        OR (coin_amount IS NOT NULL
            AND coin_amount BETWEEN 1 AND 999999
            AND item_value IS NOT NULL
            AND item_value = coin_amount
            AND source_offer_id IS NULL
            AND item_type IS NULL)
    );

-- The stored draw keeps its kind and amount, so no saga step reads the prize row again (DEC-032).
ALTER TABLE chest_order_draws
    ADD COLUMN reward_kind VARCHAR(30) DEFAULT 'ITEM' NOT NULL,
    ADD COLUMN coin_amount INTEGER;

ALTER TABLE chest_order_draws
    ADD CONSTRAINT chk_chest_order_draw_reward_kind CHECK (reward_kind IN ('ITEM', 'COINS')),
    ADD CONSTRAINT chk_chest_order_draw_coin_amount CHECK (
        (reward_kind = 'COINS' AND coin_amount >= 1) OR (reward_kind <> 'COINS' AND coin_amount IS NULL)
    );
