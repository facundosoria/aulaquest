-- Rollback: U128__drop_chat_message_request_declined_notification.sql
-- Description: Removes the template, trigger and category V128 seeded. Never applied automatically.
DELETE FROM notification_type_category
WHERE notification_type = 'CHAT_MESSAGE_REQUEST_DECLINED';

DELETE FROM notification_trigger_catalog
WHERE trigger_id = 'CHAT_MESSAGE_REQUEST_DECLINED';

DELETE FROM notification_templates
WHERE template_id = 'TPL_CHAT_MESSAGE_REQUEST_DECLINED';
