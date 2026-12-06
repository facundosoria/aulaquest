-- Reverse V89. Friend-group rooms must be gone before the tighter check constraints return.

DELETE FROM chat_unread_window
 WHERE room_kind = 'FRIEND_GROUP';

DELETE FROM chat_message_receipt
 WHERE message_id IN (
        SELECT id FROM chat_message
         WHERE channel_id IN (
                SELECT id FROM chat_channel
                 WHERE room_kind = 'FRIEND_GROUP' OR type = 'FRIEND_GROUP'));

DELETE FROM chat_message_mention
 WHERE message_id IN (
        SELECT id FROM chat_message
         WHERE channel_id IN (
                SELECT id FROM chat_channel
                 WHERE room_kind = 'FRIEND_GROUP' OR type = 'FRIEND_GROUP'));

DELETE FROM chat_message
 WHERE channel_id IN (
        SELECT id FROM chat_channel
         WHERE room_kind = 'FRIEND_GROUP' OR type = 'FRIEND_GROUP');

DELETE FROM chat_channel_member
 WHERE channel_id IN (
        SELECT id FROM chat_channel
         WHERE room_kind = 'FRIEND_GROUP' OR type = 'FRIEND_GROUP');

DELETE FROM chat_channel
 WHERE room_kind = 'FRIEND_GROUP' OR type = 'FRIEND_GROUP';

DELETE FROM notification_type_category
 WHERE notification_type IN (
        'CHAT_MENTION', 'STUDENT_INACTIVITY', 'STUDENT_INACTIVITY_ALERT',
        'NEW_DEVICE_LOGIN', 'NEW_DEVICE', 'DEVICE_LOGIN', 'CHAT_MESSAGE_BLOCKED',
        'TRADE_ITEM_PUBLISHED', 'AUCTION_STARTED', 'AUCTION_CLOSED', 'AUCTION_CANCELLED')
   AND updated_by = 'system';

DROP TABLE IF EXISTS notification_channel_preferences;
DROP TABLE IF EXISTS teacher_broadcast_batch;

ALTER TABLE chat_unread_window DROP CONSTRAINT ck_chat_unread_window_room_kind;
ALTER TABLE chat_unread_window ADD CONSTRAINT ck_chat_unread_window_room_kind
    CHECK (room_kind IN ('GROUP', 'STUDENT_PAIR', 'STUDENT_TEACHER', 'STAFF', 'ADMIN_DIRECT', 'DIRECT'));

ALTER TABLE chat_channel DROP CONSTRAINT ck_chat_channel_kind_matches_type;
ALTER TABLE chat_channel ADD CONSTRAINT ck_chat_channel_kind_matches_type
    CHECK ((room_kind = 'GROUP' AND type = 'COURSE_GROUP')
        OR (room_kind = 'STUDENT_PAIR' AND type = 'STUDENT_DIRECT')
        OR (room_kind = 'STUDENT_TEACHER' AND type = 'TEACHER_DIRECT')
        OR (room_kind IN ('STAFF', 'ADMIN_DIRECT') AND type = 'SUPPORT')
        OR (room_kind = 'DIRECT' AND type = 'DIRECT'));

ALTER TABLE chat_channel DROP CONSTRAINT ck_chat_channel_room_kind;
ALTER TABLE chat_channel ADD CONSTRAINT ck_chat_channel_room_kind
    CHECK (room_kind IN ('GROUP', 'STUDENT_PAIR', 'STUDENT_TEACHER', 'STAFF', 'ADMIN_DIRECT', 'DIRECT'));

ALTER TABLE chat_channel DROP CONSTRAINT ck_chat_channel_type;
ALTER TABLE chat_channel ADD CONSTRAINT ck_chat_channel_type
    CHECK (type IN ('COURSE_GROUP', 'STUDENT_DIRECT', 'TEACHER_DIRECT', 'SUPPORT', 'DIRECT'));
