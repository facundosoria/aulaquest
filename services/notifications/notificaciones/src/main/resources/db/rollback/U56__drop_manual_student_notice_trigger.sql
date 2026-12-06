-- Rollback: U56__drop_manual_student_notice_trigger.sql
-- Description: Removes the manual student notice template, trigger and category mapping seeded by V56.

DELETE FROM notification_type_category WHERE notification_type = 'MANUAL_STUDENT_NOTICE_REQUESTED';

DELETE FROM notification_trigger_catalog WHERE trigger_id = 'MANUAL_STUDENT_NOTICE_REQUESTED';

DELETE FROM notification_templates WHERE event_type = 'MANUAL_STUDENT_NOTICE_REQUESTED';
