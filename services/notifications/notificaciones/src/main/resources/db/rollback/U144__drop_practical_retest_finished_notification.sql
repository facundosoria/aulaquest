-- Rollback: U144__drop_practical_retest_finished_notification.sql
-- Description: Removes the template, trigger and category mapping seeded by V144.

DELETE FROM notification_type_category WHERE notification_type IN ('PRACTICAL_RETEST_FINISHED');

DELETE FROM notification_trigger_catalog WHERE trigger_id IN ('PRACTICAL_RETEST_FINISHED');

DELETE FROM notification_templates WHERE event_type IN ('PRACTICAL_RETEST_FINISHED');
