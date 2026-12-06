-- G09-HU43: explicit allowed item effects migration.
-- Versions that permitted items (or NULL pre-V30) with empty effects
-- are migrated to explicitly allow all three canonical item effects.
UPDATE challenge_version
   SET allowed_item_effects = 'BOOST_COINS,BOOST_XP,SHIELD'
 WHERE COALESCE(items_allowed, TRUE) = TRUE
   AND COALESCE(TRIM(allowed_item_effects), '') = '';
