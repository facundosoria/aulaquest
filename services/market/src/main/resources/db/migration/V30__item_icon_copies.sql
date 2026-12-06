-- Task #13385 (DEC-046 §5): copies keep the item icon of their source, so editing the offer later
-- changes nothing already bought or won. Nullable: a copy without an item has no icon.
ALTER TABLE orders
    ADD COLUMN icon_shape   INTEGER,
    ADD COLUMN icon_variant VARCHAR(16),
    ADD CONSTRAINT chk_order_icon_shape_range CHECK (icon_shape BETWEEN 1 AND 4);

ALTER TABLE goal
    ADD COLUMN icon_shape   INTEGER,
    ADD COLUMN icon_variant VARCHAR(16),
    ADD CONSTRAINT chk_goal_icon_shape_range CHECK (icon_shape BETWEEN 1 AND 4);

-- AuctionItemSnapshot is embedded by auctions, chest_rewards and chest_order_draws.
ALTER TABLE auctions
    ADD COLUMN icon_shape   INTEGER,
    ADD COLUMN icon_variant VARCHAR(16),
    ADD CONSTRAINT chk_auction_icon_shape_range CHECK (icon_shape BETWEEN 1 AND 4);

ALTER TABLE chest_rewards
    ADD COLUMN icon_shape   INTEGER,
    ADD COLUMN icon_variant VARCHAR(16),
    ADD CONSTRAINT chk_chest_reward_icon_shape_range CHECK (icon_shape BETWEEN 1 AND 4);

ALTER TABLE chest_order_draws
    ADD COLUMN icon_shape   INTEGER,
    ADD COLUMN icon_variant VARCHAR(16),
    ADD CONSTRAINT chk_chest_order_draw_icon_shape_range CHECK (icon_shape BETWEEN 1 AND 4);

-- The V29 cuts, for copies whose source offer is absent; ItemIcon.derivedShape mirrors them.
CREATE FUNCTION pg_temp.derived_icon_shape(item_type TEXT, charges INTEGER, lives INTEGER, multiplier NUMERIC)
    RETURNS INTEGER LANGUAGE sql IMMUTABLE AS $$
    SELECT CASE item_type
        WHEN 'SHIELD' THEN GREATEST(1, LEAST(4, COALESCE(charges, 1)))
        WHEN 'LIFE' THEN GREATEST(1, LEAST(3, COALESCE(lives, 1)))
        ELSE CASE
            WHEN multiplier IS NULL OR multiplier <= 1.25 THEN 1
            WHEN multiplier <= 1.75 THEN 2
            ELSE 3
        END
    END
$$;

-- 1. Copies with a surviving source offer take its icon.
UPDATE orders o SET icon_shape = c.icon_shape, icon_variant = c.icon_variant
FROM course_catalog_offers c
WHERE o.order_kind = 'DIRECT' AND c.id = o.offer_id;

UPDATE goal g SET icon_shape = c.icon_shape, icon_variant = c.icon_variant
FROM course_catalog_offers c
WHERE g.item_type IS NOT NULL AND c.id = g.source_offer_id;

UPDATE auctions a SET icon_shape = c.icon_shape, icon_variant = c.icon_variant
FROM course_catalog_offers c
WHERE a.item_type IS NOT NULL AND c.id = a.source_offer_id;

UPDATE chest_rewards r SET icon_shape = c.icon_shape, icon_variant = c.icon_variant
FROM course_catalog_offers c
WHERE r.item_type IS NOT NULL AND c.id = r.source_offer_id;

-- 2. The rest derive the shape from their own configuration, with the default colour.
UPDATE goal SET icon_variant = 'default', icon_shape = pg_temp.derived_icon_shape(item_type,
        (item_configuration::jsonb ->> 'charges')::INTEGER,
        (item_configuration::jsonb ->> 'lives_granted')::INTEGER,
        (item_configuration::jsonb ->> 'multiplier')::NUMERIC)
WHERE item_type IS NOT NULL AND icon_shape IS NULL;

UPDATE auctions SET icon_variant = 'default',
    icon_shape = pg_temp.derived_icon_shape(item_type, item_charges, item_lives_granted, item_multiplier)
WHERE item_type IS NOT NULL AND icon_shape IS NULL;

UPDATE chest_rewards SET icon_variant = 'default',
    icon_shape = pg_temp.derived_icon_shape(item_type, item_charges, item_lives_granted, item_multiplier)
WHERE item_type IS NOT NULL AND icon_shape IS NULL;

-- 3. A chest draw takes the icon of its prize, filled above.
UPDATE chest_order_draws d SET icon_shape = r.icon_shape, icon_variant = r.icon_variant
FROM chest_rewards r
WHERE d.item_type IS NOT NULL AND r.id = d.reward_id;

UPDATE chest_order_draws SET icon_variant = 'default',
    icon_shape = pg_temp.derived_icon_shape(item_type, item_charges, item_lives_granted, item_multiplier)
WHERE item_type IS NOT NULL AND icon_shape IS NULL;

DROP FUNCTION pg_temp.derived_icon_shape(TEXT, INTEGER, INTEGER, NUMERIC);
