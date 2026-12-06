-- Migration: V135__community_preference_category.sql
-- Description: Community notices get their own preference category, COMUNIDAD (#379). Until now they
-- counted as SISTEMA, so whoever silenced SISTEMA also silenced community notices: the bell since
-- #378 and Telegram/Discord before it. Copy each SISTEMA preference to COMUNIDAD so nobody starts
-- receiving what they had turned off. Rows that already exist are kept as they are.

INSERT INTO notification_preferences (user_id, category, enabled, sound_enabled, chat_sound_enabled, updated_at)
SELECT user_id, 'COMUNIDAD', enabled, sound_enabled, chat_sound_enabled, updated_at
FROM notification_preferences
WHERE category = 'SISTEMA'
ON CONFLICT (user_id, category) DO NOTHING;

INSERT INTO notification_channel_preferences (user_id, category, channel, enabled, updated_at)
SELECT user_id, 'COMUNIDAD', channel, enabled, updated_at
FROM notification_channel_preferences
WHERE category = 'SISTEMA'
ON CONFLICT (user_id, category, channel) DO NOTHING;

-- 1:1 Telegram/Discord: community notices were sent under SYSTEM. An account subscribed to SYSTEM
-- keeps receiving them under COMMUNITY.
UPDATE user_external_account
SET telegram_categories = telegram_categories || ',COMMUNITY'
WHERE ',' || telegram_categories || ',' LIKE '%,SYSTEM,%'
  AND ',' || telegram_categories || ',' NOT LIKE '%,COMMUNITY,%';

UPDATE user_external_account
SET discord_categories = discord_categories || ',COMMUNITY'
WHERE ',' || discord_categories || ',' LIKE '%,SYSTEM,%'
  AND ',' || discord_categories || ',' NOT LIKE '%,COMMUNITY,%';
