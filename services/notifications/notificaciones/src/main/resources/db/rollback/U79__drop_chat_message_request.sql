-- Rollback: U79__drop_chat_message_request.sql
-- Description: Undoes V79 (global direct chat and message requests).
--
-- The DIRECT rooms are deleted with their memberships and requests. Messages are never deleted
-- here (chat_message does not cascade, on purpose): with messages in a DIRECT room the rollback stops
-- and somebody has to decide what happens to them first.

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM chat_message m JOIN chat_channel c ON c.id = m.channel_id
               WHERE c.room_kind = 'DIRECT') THEN
        RAISE EXCEPTION 'DIRECT rooms still hold messages; move or delete them before rolling back V79';
    END IF;
END $$;

DELETE FROM notification_type_category WHERE notification_type = 'CHAT_MESSAGE_REQUEST';
DELETE FROM notification_trigger_catalog WHERE trigger_id = 'CHAT_MESSAGE_REQUEST';
DELETE FROM notification_templates WHERE template_id = 'TPL_CHAT_MESSAGE_REQUEST';

DROP TABLE IF EXISTS chat_message_request;

DELETE FROM chat_unread_window WHERE room_kind = 'DIRECT';
DELETE FROM chat_channel WHERE room_kind = 'DIRECT';

ALTER TABLE chat_unread_window DROP CONSTRAINT ck_chat_unread_window_room_kind;
ALTER TABLE chat_unread_window ADD CONSTRAINT ck_chat_unread_window_room_kind
    CHECK (room_kind IN ('GROUP', 'STUDENT_PAIR', 'STUDENT_TEACHER', 'STAFF', 'ADMIN_DIRECT'));

ALTER TABLE chat_channel DROP CONSTRAINT ck_chat_channel_kind_matches_type;
ALTER TABLE chat_channel ADD CONSTRAINT ck_chat_channel_kind_matches_type
    CHECK ((room_kind = 'GROUP' AND type = 'COURSE_GROUP')
        OR (room_kind = 'STUDENT_PAIR' AND type = 'STUDENT_DIRECT')
        OR (room_kind = 'STUDENT_TEACHER' AND type = 'TEACHER_DIRECT')
        OR (room_kind IN ('STAFF', 'ADMIN_DIRECT') AND type = 'SUPPORT'));

ALTER TABLE chat_channel DROP CONSTRAINT ck_chat_channel_room_kind;
ALTER TABLE chat_channel ADD CONSTRAINT ck_chat_channel_room_kind
    CHECK (room_kind IN ('GROUP', 'STUDENT_PAIR', 'STUDENT_TEACHER', 'STAFF', 'ADMIN_DIRECT'));

ALTER TABLE chat_channel DROP CONSTRAINT ck_chat_channel_type;
ALTER TABLE chat_channel ADD CONSTRAINT ck_chat_channel_type
    CHECK (type IN ('COURSE_GROUP', 'STUDENT_DIRECT', 'TEACHER_DIRECT', 'SUPPORT'));
