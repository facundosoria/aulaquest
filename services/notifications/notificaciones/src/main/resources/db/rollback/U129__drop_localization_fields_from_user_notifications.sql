-- Rollback: U129__drop_localization_fields_from_user_notifications.sql
-- Description: Removes params and text_source columns added in V129.
ALTER TABLE user_notifications
    DROP COLUMN IF EXISTS params,
    DROP COLUMN IF EXISTS text_source;
