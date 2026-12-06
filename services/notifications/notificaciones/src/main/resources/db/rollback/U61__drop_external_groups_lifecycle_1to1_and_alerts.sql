ALTER TABLE user_notifications
    DROP COLUMN IF EXISTS action_type,
    DROP COLUMN IF EXISTS action_label,
    DROP COLUMN IF EXISTS action_payload,
    DROP COLUMN IF EXISTS action_executed_at;

DROP TABLE IF EXISTS course_alert_rule;

DROP INDEX IF EXISTS idx_user_external_bind_code_hash;

DROP TABLE IF EXISTS user_external_bind_code;

DROP TABLE IF EXISTS user_external_account;

ALTER TABLE course_external_group
    DROP COLUMN IF EXISTS telegram_thread_id,
    DROP COLUMN IF EXISTS discord_thread_id,
    DROP COLUMN IF EXISTS discord_thread_name,
    DROP COLUMN IF EXISTS status,
    DROP COLUMN IF EXISTS closed_at,
    DROP COLUMN IF EXISTS closed_by;
