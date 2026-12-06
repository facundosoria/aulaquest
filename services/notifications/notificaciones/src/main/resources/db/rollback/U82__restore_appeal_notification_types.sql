-- Rollback for V82__remove_appeal_notification_types.sql
-- Restores the appeal notification type rows deleted from notification_type_category.
-- Category values match the seeding in V43.
INSERT INTO notification_type_category (notification_type, category)
VALUES
    ('CHAT_APPEAL_OPENED', 'CHAT'),
    ('APPEAL_RESOLUTION',  'CHAT')
ON CONFLICT DO NOTHING;
