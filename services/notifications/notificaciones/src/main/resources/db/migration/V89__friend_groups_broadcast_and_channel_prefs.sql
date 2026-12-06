-- Friend groups, durable broadcast idempotency, and per-channel notification preferences.

ALTER TABLE chat_channel DROP CONSTRAINT ck_chat_channel_type;
ALTER TABLE chat_channel ADD CONSTRAINT ck_chat_channel_type
    CHECK (type IN ('COURSE_GROUP', 'STUDENT_DIRECT', 'TEACHER_DIRECT', 'SUPPORT', 'DIRECT', 'FRIEND_GROUP'));

ALTER TABLE chat_channel DROP CONSTRAINT ck_chat_channel_room_kind;
ALTER TABLE chat_channel ADD CONSTRAINT ck_chat_channel_room_kind
    CHECK (room_kind IN ('GROUP', 'STUDENT_PAIR', 'STUDENT_TEACHER', 'STAFF', 'ADMIN_DIRECT', 'DIRECT', 'FRIEND_GROUP'));

ALTER TABLE chat_channel DROP CONSTRAINT ck_chat_channel_kind_matches_type;
ALTER TABLE chat_channel ADD CONSTRAINT ck_chat_channel_kind_matches_type
    CHECK ((room_kind = 'GROUP' AND type = 'COURSE_GROUP')
        OR (room_kind = 'STUDENT_PAIR' AND type = 'STUDENT_DIRECT')
        OR (room_kind = 'STUDENT_TEACHER' AND type = 'TEACHER_DIRECT')
        OR (room_kind IN ('STAFF', 'ADMIN_DIRECT') AND type = 'SUPPORT')
        OR (room_kind = 'DIRECT' AND type = 'DIRECT')
        OR (room_kind = 'FRIEND_GROUP' AND type = 'FRIEND_GROUP'));

ALTER TABLE chat_unread_window DROP CONSTRAINT ck_chat_unread_window_room_kind;
ALTER TABLE chat_unread_window ADD CONSTRAINT ck_chat_unread_window_room_kind
    CHECK (room_kind IN ('GROUP', 'STUDENT_PAIR', 'STUDENT_TEACHER', 'STAFF', 'ADMIN_DIRECT', 'DIRECT', 'FRIEND_GROUP'));

CREATE TABLE teacher_broadcast_batch (
    id UUID NOT NULL,
    teacher_id UUID NOT NULL,
    batch_id VARCHAR(120) NOT NULL,
    response_json TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_teacher_broadcast_batch PRIMARY KEY (id),
    CONSTRAINT uq_teacher_broadcast_batch UNIQUE (teacher_id, batch_id)
);

CREATE INDEX idx_teacher_broadcast_batch_expires ON teacher_broadcast_batch (expires_at);

CREATE TABLE notification_channel_preferences (
    user_id UUID NOT NULL,
    category VARCHAR(50) NOT NULL,
    channel VARCHAR(20) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_notification_channel_preferences PRIMARY KEY (user_id, category, channel),
    CONSTRAINT ck_notification_channel_preferences_channel
        CHECK (channel IN ('IN_APP', 'EMAIL', 'TELEGRAM', 'DISCORD'))
);

CREATE INDEX idx_notification_channel_preferences_user
    ON notification_channel_preferences (user_id);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'CHAT_MENTION', 'CHAT', 'system', TIMESTAMPTZ '2026-10-23T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'CHAT_MENTION');

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'STUDENT_INACTIVITY', 'COURSES', 'system', TIMESTAMPTZ '2026-10-23T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'STUDENT_INACTIVITY');

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'STUDENT_INACTIVITY_ALERT', 'COURSES', 'system', TIMESTAMPTZ '2026-10-23T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'STUDENT_INACTIVITY_ALERT');

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'NEW_DEVICE_LOGIN', 'ACCOUNT', 'system', TIMESTAMPTZ '2026-10-23T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'NEW_DEVICE_LOGIN');

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'NEW_DEVICE', 'ACCOUNT', 'system', TIMESTAMPTZ '2026-10-23T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'NEW_DEVICE');

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'DEVICE_LOGIN', 'ACCOUNT', 'system', TIMESTAMPTZ '2026-10-23T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'DEVICE_LOGIN');

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'CHAT_MESSAGE_BLOCKED', 'CHAT', 'system', TIMESTAMPTZ '2026-10-23T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'CHAT_MESSAGE_BLOCKED');

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'TRADE_ITEM_PUBLISHED', 'MARKET', 'system', TIMESTAMPTZ '2026-10-23T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'TRADE_ITEM_PUBLISHED');

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'AUCTION_STARTED', 'MARKET', 'system', TIMESTAMPTZ '2026-10-23T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'AUCTION_STARTED');

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'AUCTION_CLOSED', 'MARKET', 'system', TIMESTAMPTZ '2026-10-23T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'AUCTION_CLOSED');

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'AUCTION_CANCELLED', 'MARKET', 'system', TIMESTAMPTZ '2026-10-23T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'AUCTION_CANCELLED');
