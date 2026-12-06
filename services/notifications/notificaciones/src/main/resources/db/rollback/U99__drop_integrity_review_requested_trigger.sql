-- Rollback: U99__drop_integrity_review_requested_trigger.sql
-- Description: Removes the integrity review template, trigger and category mapping seeded by V99.

DELETE FROM notification_type_category WHERE notification_type IN ('INTEGRITY_REVIEW_REQUESTED');

DELETE FROM notification_trigger_catalog WHERE trigger_id IN ('INTEGRITY_REVIEW_REQUESTED');

DELETE FROM notification_templates WHERE event_type IN ('INTEGRITY_REVIEW_REQUESTED');
