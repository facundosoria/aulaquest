-- Rollback: U63__drop_terms_version_notifications.sql
-- Description: Removes the terms version templates, triggers, category mappings and the reference_key and
-- source_event_id columns added by V63.

DELETE FROM notification_type_category WHERE notification_type IN ('TERMS_VERSION_SCHEDULED', 'TERMS_VERSION_SCHEDULE_CANCELLED', 'TERMS_VERSION_PUBLISHED', 'TERMS_VERSION_ENFORCEMENT_REACHED');

DELETE FROM notification_trigger_catalog WHERE trigger_id IN ('TERMS_VERSION_SCHEDULED', 'TERMS_VERSION_SCHEDULE_CANCELLED', 'TERMS_VERSION_PUBLISHED', 'TERMS_VERSION_ENFORCEMENT_REACHED');

DELETE FROM notification_templates WHERE event_type IN ('TERMS_VERSION_SCHEDULED', 'TERMS_VERSION_SCHEDULE_CANCELLED', 'TERMS_VERSION_PUBLISHED', 'TERMS_VERSION_PUBLISHED_REQUIRES_APPROVAL', 'TERMS_VERSION_ENFORCEMENT_REACHED');

DROP INDEX IF EXISTS idx_user_notifications_source_event;

DROP INDEX IF EXISTS idx_user_notifications_type_reference;

ALTER TABLE user_notifications
    DROP COLUMN IF EXISTS source_event_id,
    DROP COLUMN IF EXISTS reference_key;
