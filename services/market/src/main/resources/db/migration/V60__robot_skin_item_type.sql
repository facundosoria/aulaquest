-- Migration V60: ROBOT_SKIN item type (cosmetic skins of the practical challenge robot)

-- 1. The three item_type CHECK constraints admit ROBOT_SKIN. The other tables with item_type
--    (auctions, chests, goals) are NOT widened: a skin is not a valid prize there.
ALTER TABLE course_catalog_offers DROP CONSTRAINT course_catalog_offers_item_type_check;
ALTER TABLE course_catalog_offers
    ADD CONSTRAINT course_catalog_offers_item_type_check
        CHECK (item_type IN ('SHIELD', 'BOOST_XP', 'BOOST_COINS', 'LIFE', 'AI_CREDITS', 'ROBOT_SKIN'));

ALTER TABLE item_base_templates DROP CONSTRAINT item_base_templates_item_type_check;
ALTER TABLE item_base_templates
    ADD CONSTRAINT item_base_templates_item_type_check
        CHECK (item_type IN ('SHIELD', 'BOOST_XP', 'BOOST_COINS', 'LIFE', 'AI_CREDITS', 'ROBOT_SKIN'));

ALTER TABLE orders DROP CONSTRAINT orders_item_type_check;
ALTER TABLE orders
    ADD CONSTRAINT orders_item_type_check
        CHECK (item_type IN ('SHIELD', 'BOOST_XP', 'BOOST_COINS', 'LIFE', 'AI_CREDITS', 'ROBOT_SKIN'));

-- 2. One offer per skin, course and organization: the concurrent auto-seed settles its race
--    with this index (the losing insert fails and is ignored).
CREATE UNIQUE INDEX uk_offers_robot_skin_per_course
    ON course_catalog_offers (organization_id, course_id, template_id)
    WHERE item_type = 'ROBOT_SKIN';

-- 3. Base templates of the three paid skins (mirror of seed/base-templates.json and of
--    RobotSkins; default prices are 150 / 400 / 900).
INSERT INTO item_base_templates (
    template_id, item_type, name, description, icon, default_coin_price,
    default_usable_in_exams, active, deleted, created_at, updated_at
) VALUES
    ('tpl-skin-robot-red', 'ROBOT_SKIN', 'Skin de robot: Rojo',
     'Cambia el color del robot de los desafíos prácticos a rojo. Es solo estética: no modifica ningún resultado.',
     'robot-red', 150, false, true, false, NOW(), NOW()),
    ('tpl-skin-robot-silver', 'ROBOT_SKIN', 'Skin de robot: Plateado',
     'Cambia el robot de los desafíos prácticos a un acabado metálico plateado. Es solo estética: no modifica ningún resultado.',
     'robot-silver', 400, false, true, false, NOW(), NOW()),
    ('tpl-skin-robot-gold', 'ROBOT_SKIN', 'Skin de robot: Dorado',
     'Cambia el robot de los desafíos prácticos a un acabado metálico dorado. Es solo estética: no modifica ningún resultado.',
     'robot-gold', 900, false, true, false, NOW(), NOW())
ON CONFLICT (template_id) DO NOTHING;
