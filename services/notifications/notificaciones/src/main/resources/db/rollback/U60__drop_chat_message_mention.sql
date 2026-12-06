-- Rollback: U60__drop_chat_message_mention.sql
-- Description: Removes the chat mention table, template, trigger and category mapping seeded by V60.

DELETE FROM notification_type_category WHERE notification_type = 'CHAT_MENTION';

DELETE FROM notification_trigger_catalog WHERE trigger_id = 'CHAT_MENTION';

DELETE FROM notification_templates WHERE event_type = 'CHAT_MENTION';

DROP TABLE IF EXISTS chat_message_mention;
