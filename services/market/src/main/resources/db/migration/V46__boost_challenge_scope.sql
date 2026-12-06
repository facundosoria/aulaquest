-- boost-challenge-scope: XP and coin boosts now carry the shield's challenge scope and exam eligibility.
-- Before this change no professor could choose them and every boost was delivered as ALL + usable in
-- exams, so existing boosts get exactly those values. usable_in_exams = FALSE on a boost offer or
-- template was the mapper's default for a missing value, not a decision, so it is overwritten too.
UPDATE course_catalog_offers SET applicable_challenges = 'ALL', usable_in_exams = TRUE
WHERE item_type IN ('BOOST_XP', 'BOOST_COINS');
UPDATE item_base_templates SET default_applicable_challenges = 'ALL', default_usable_in_exams = TRUE
WHERE item_type IN ('BOOST_XP', 'BOOST_COINS');
-- Frozen copies (auction lots, chest prizes and draws) keep any value they already have.
UPDATE auctions SET item_applicable_challenges = COALESCE(item_applicable_challenges, 'ALL'),
    item_usable_in_exams = COALESCE(item_usable_in_exams, TRUE)
WHERE item_type IN ('BOOST_XP', 'BOOST_COINS');
UPDATE chest_rewards SET item_applicable_challenges = COALESCE(item_applicable_challenges, 'ALL'),
    item_usable_in_exams = COALESCE(item_usable_in_exams, TRUE)
WHERE item_type IN ('BOOST_XP', 'BOOST_COINS');
UPDATE chest_order_draws SET item_applicable_challenges = COALESCE(item_applicable_challenges, 'ALL'),
    item_usable_in_exams = COALESCE(item_usable_in_exams, TRUE)
WHERE item_type IN ('BOOST_XP', 'BOOST_COINS');
-- Goals keep their mechanics as JSON text; their boosts never stored either key.
UPDATE goal SET item_configuration = jsonb_set(jsonb_set(item_configuration::jsonb,
        '{applicable_challenges}', '"ALL"'), '{usable_in_exams}', 'true')::text
WHERE item_type IN ('BOOST_XP', 'BOOST_COINS') AND item_configuration IS NOT NULL;
