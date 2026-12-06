-- Rollback for V135__community_preference_category.sql
-- Drops the COMUNIDAD preferences and the COMMUNITY 1:1 subscription. Community notices go back to
-- following SISTEMA and SYSTEM, as before V135.

DELETE FROM notification_channel_preferences WHERE category = 'COMUNIDAD';

DELETE FROM notification_preferences WHERE category = 'COMUNIDAD';

UPDATE user_external_account
SET telegram_categories = NULLIF(TRIM(BOTH ',' FROM REPLACE(',' || telegram_categories || ',', ',COMMUNITY,', ',')), '')
WHERE ',' || telegram_categories || ',' LIKE '%,COMMUNITY,%';

UPDATE user_external_account
SET discord_categories = NULLIF(TRIM(BOTH ',' FROM REPLACE(',' || discord_categories || ',', ',COMMUNITY,', ',')), '')
WHERE ',' || discord_categories || ',' LIKE '%,COMMUNITY,%';
