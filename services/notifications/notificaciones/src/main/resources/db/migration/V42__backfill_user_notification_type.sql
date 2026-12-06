-- Migration: V42__backfill_user_notification_type.sql
-- Description: Every bell row carries the event type that produced it, so the category filter
-- (notification categories catalog) can resolve it. Until now only market rows stored a type.

-- 1. Rows delivered through InAppChannel reuse the id of the source notification, which keeps
--    the event type. That covers system alerts, reminders, security and IA governance alerts.
UPDATE user_notifications u
SET notification_type = n.event_type
FROM notifications n
WHERE n.id = u.id
  AND u.notification_type IS NULL
  AND char_length(n.event_type) <= 50;

-- 2. Challenge-publish rows are the only ones that carry a desafio_id.
UPDATE user_notifications
SET notification_type = 'CHALLENGE_PUBLISHED'
WHERE notification_type IS NULL
  AND desafio_id IS NOT NULL;

-- 3. Appeal rows written by ChatBellNotifier have a 'chat:appeals:<actor>' title.
UPDATE user_notifications
SET notification_type = 'CHAT_APPEAL_OPENED'
WHERE notification_type IS NULL
  AND title LIKE 'chat:appeals:%';

-- 4. Remaining chat rows ('chat:<place>:<actor>' titles or /chat deep links) are message alerts.
--    Appeal resolutions written before this migration also used a 'chat:direct:' title and cannot
--    be told apart, so they fall into CHAT_MESSAGE_SENT, which shares the same category.
UPDATE user_notifications
SET notification_type = 'CHAT_MESSAGE_SENT'
WHERE notification_type IS NULL
  AND (title LIKE 'chat:%' OR target_url LIKE '/chat/%');

-- Rows still without a type resolve to the OTHER category at read time.

CREATE INDEX idx_user_notifications_type
    ON user_notifications (user_id, notification_type, created_at DESC);
