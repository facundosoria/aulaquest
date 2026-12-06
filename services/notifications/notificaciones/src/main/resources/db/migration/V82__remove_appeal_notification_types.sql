-- Migration: V82__remove_appeal_notification_types.sql
-- Description: Removes the appeal-specific notification type mappings seeded in V43 (HU 3/11 - A1).
--    CHAT_APPEAL_OPENED — student receives when a reviewer opens an appeal on their message.
--    APPEAL_RESOLUTION  — student receives when the appeal verdict is published.
-- Both notification types are dead code once the appeal circuit is removed.

DELETE FROM notification_type_category
WHERE notification_type IN ('CHAT_APPEAL_OPENED', 'APPEAL_RESOLUTION');
