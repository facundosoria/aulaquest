-- Migration: V79__create_chat_message_request.sql
-- Description: Global direct chat and message requests.
--
-- The chat no longer lives inside a course: two people have a single DIRECT room, bound to no
-- course, whatever courses they share. The first contact is a request: the requester's first
-- message waits in the room, visible only to them, until the recipient accepts it ("{Nombre} quiere
-- enviarte un mensaje"). A request between people who share no active course lands in SPAM.
--
-- The course-bound direct kinds (STUDENT_PAIR, STUDENT_TEACHER) stay until the cleanup task.

ALTER TABLE chat_channel DROP CONSTRAINT ck_chat_channel_type;
ALTER TABLE chat_channel ADD CONSTRAINT ck_chat_channel_type
    CHECK (type IN ('COURSE_GROUP', 'STUDENT_DIRECT', 'TEACHER_DIRECT', 'SUPPORT', 'DIRECT'));

ALTER TABLE chat_channel DROP CONSTRAINT ck_chat_channel_room_kind;
ALTER TABLE chat_channel ADD CONSTRAINT ck_chat_channel_room_kind
    CHECK (room_kind IN ('GROUP', 'STUDENT_PAIR', 'STUDENT_TEACHER', 'STAFF', 'ADMIN_DIRECT', 'DIRECT'));

ALTER TABLE chat_channel DROP CONSTRAINT ck_chat_channel_kind_matches_type;
ALTER TABLE chat_channel ADD CONSTRAINT ck_chat_channel_kind_matches_type
    CHECK ((room_kind = 'GROUP' AND type = 'COURSE_GROUP')
        OR (room_kind = 'STUDENT_PAIR' AND type = 'STUDENT_DIRECT')
        OR (room_kind = 'STUDENT_TEACHER' AND type = 'TEACHER_DIRECT')
        OR (room_kind IN ('STAFF', 'ADMIN_DIRECT') AND type = 'SUPPORT')
        OR (room_kind = 'DIRECT' AND type = 'DIRECT'));

ALTER TABLE chat_unread_window DROP CONSTRAINT ck_chat_unread_window_room_kind;
ALTER TABLE chat_unread_window ADD CONSTRAINT ck_chat_unread_window_room_kind
    CHECK (room_kind IN ('GROUP', 'STUDENT_PAIR', 'STUDENT_TEACHER', 'STAFF', 'ADMIN_DIRECT', 'DIRECT'));

-- One request per DIRECT room, so per pair. When the recipient of a request writes back, the same
-- row is accepted instead of opening a second one.
CREATE TABLE chat_message_request (
    id UUID PRIMARY KEY,
    channel_id UUID NOT NULL,
    requester_id UUID NOT NULL,
    recipient_id UUID NOT NULL,
    status VARCHAR(20) NOT NULL,
    -- INBOX when the pair shared an active course at the time of the request, SPAM otherwise.
    folder VARCHAR(10) NOT NULL,
    -- The message shown as the preview. Null until it is stored, and while a blocked one is retried.
    first_message_id UUID,
    requested_at TIMESTAMP WITH TIME ZONE NOT NULL,
    decided_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uk_chat_message_request_channel UNIQUE (channel_id),
    CONSTRAINT fk_chat_message_request_channel
        FOREIGN KEY (channel_id) REFERENCES chat_channel (id) ON DELETE CASCADE,
    CONSTRAINT ck_chat_message_request_status CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED')),
    CONSTRAINT ck_chat_message_request_folder CHECK (folder IN ('INBOX', 'SPAM')),
    CONSTRAINT ck_chat_message_request_pair CHECK (requester_id <> recipient_id),
    CONSTRAINT ck_chat_message_request_decided_at
        CHECK (decided_at IS NULL OR decided_at >= requested_at)
);

-- The recipient's folders and their counters.
CREATE INDEX idx_chat_message_request_recipient
    ON chat_message_request (recipient_id, status, folder, requested_at DESC);

-- The requests a person sent.
CREATE INDEX idx_chat_message_request_requester
    ON chat_message_request (requester_id, status);

INSERT INTO notification_templates (template_id, version, event_type, title_template, body_template,
                                    required_variables, fallback_values, variable_types, status,
                                    updated_by_admin_id, updated_at) VALUES
    ('TPL_CHAT_MESSAGE_REQUEST', 1, 'CHAT_MESSAGE_REQUEST', '{{requester_name}} quiere enviarte un mensaje',
     '{{preview}}', '["requester_name"]', '{"requester_name":"Alguien","preview":""}',
     '{"requester_name":"STRING","preview":"STRING"}', 'APROBADA', 'system',
     TIMESTAMPTZ '2026-10-22T00:00:00Z');

INSERT INTO notification_trigger_catalog (id, trigger_id, trigger_name, template_id, status, channel,
                                          updated_by_admin_id, created_at, updated_at, version,
                                          system_required) VALUES
    ('44444444-1111-4111-8111-111111111130', 'CHAT_MESSAGE_REQUEST', 'Solicitud de mensaje',
     'TPL_CHAT_MESSAGE_REQUEST', 'ACTIVO', 'IN_APP', 'system',
     TIMESTAMPTZ '2026-10-22T00:00:00Z', TIMESTAMPTZ '2026-10-22T00:00:00Z', 0, TRUE);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('CHAT_MESSAGE_REQUEST', 'CHAT', 'system', TIMESTAMPTZ '2026-10-22T00:00:00Z', 0);
