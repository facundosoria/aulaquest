-- XP prizes in chests (DEC-031, DEC-033, DEC-035 H6). Additive: every stored prize and draw is an ITEM or COINS.
-- An XP prize has no source offer, no item copy and no value in coins: DEC-031 rejects a fixed exchange rate
-- between XP and coins, so item_value stays NULL and the professor always picks the rarity. The upper bound is
-- ChestLimits.MAX_XP_PRIZE, below Roadmap's MAX_XP_PER_EVENT.
ALTER TABLE chest_rewards DROP CONSTRAINT chk_chest_reward_kind;

ALTER TABLE chest_rewards
    ADD COLUMN xp_amount INTEGER;

ALTER TABLE chest_rewards
    ADD CONSTRAINT chk_chest_reward_kind CHECK (reward_kind IN ('ITEM', 'COINS', 'XP')),
    ADD CONSTRAINT chk_chest_reward_xp_only_for_xp CHECK (reward_kind = 'XP' OR xp_amount IS NULL),
    ADD CONSTRAINT chk_chest_reward_xp_complete CHECK (
        reward_kind <> 'XP'
        OR (xp_amount IS NOT NULL
            AND xp_amount BETWEEN 1 AND 999999
            AND item_value IS NULL
            AND coin_amount IS NULL
            AND source_offer_id IS NULL
            AND item_type IS NULL)
    );

-- The stored draw keeps its kind and amount, so no saga step reads the prize row again (DEC-032).
ALTER TABLE chest_order_draws DROP CONSTRAINT chk_chest_order_draw_reward_kind;

ALTER TABLE chest_order_draws
    ADD COLUMN xp_amount INTEGER;

ALTER TABLE chest_order_draws
    ADD CONSTRAINT chk_chest_order_draw_reward_kind CHECK (reward_kind IN ('ITEM', 'COINS', 'XP')),
    ADD CONSTRAINT chk_chest_order_draw_xp_amount CHECK (
        (reward_kind = 'XP' AND xp_amount >= 1) OR (reward_kind <> 'XP' AND xp_amount IS NULL)
    );
