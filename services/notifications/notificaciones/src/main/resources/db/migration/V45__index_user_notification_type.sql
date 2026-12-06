-- Migration: V45__index_user_notification_type.sql
-- The admin screen lists the notification types that have no category
-- (SELECT DISTINCT notification_type ... WHERE NOT EXISTS mapping). The index from V42 leads with
-- user_id, so it cannot serve a global DISTINCT and that query would scan the whole table. This
-- index lets PostgreSQL answer it with an index-only scan.
CREATE INDEX IF NOT EXISTS idx_user_notifications_notification_type
    ON user_notifications (notification_type)
    WHERE notification_type IS NOT NULL;
