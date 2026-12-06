-- Migration: V2__create_chat_message_appeals.sql
-- Description: Appeal requests over a blocked message (HU 4/5, T01). One appeal per message (BR-01).
--
-- This was V1 while Flyway was disabled in this module, so it had never been applied anywhere. It
-- moved behind V1__create_chat_core_schema because it references chat_message and chat_channel,
-- which that migration creates.
--
-- Changes made while renumbering, none of them semantic:
--   - dropped CREATE ... IF NOT EXISTS: Flyway already guarantees a migration runs once, and the
--     guard hides a schema that diverged instead of failing on it;
--   - added the foreign keys, now that the referenced tables exist in V1: an appeal over a message
--     that does not exist was previously insertable;
--   - added the CHECK for appeal_status, whose values are the closed AppealStatus enum.

CREATE TABLE chat_message_appeals (
    appeal_id UUID PRIMARY KEY,
    message_id UUID NOT NULL,
    incident_id UUID,
    student_id UUID NOT NULL,
    course_id UUID,
    channel_id UUID NOT NULL,
    appeal_reason VARCHAR(500) NOT NULL,
    appeal_status VARCHAR(50) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_chat_message_appeals_message_id UNIQUE (message_id),
    CONSTRAINT fk_chat_message_appeals_message
        FOREIGN KEY (message_id) REFERENCES chat_message (id),
    CONSTRAINT fk_chat_message_appeals_channel
        FOREIGN KEY (channel_id) REFERENCES chat_channel (id),
    CONSTRAINT ck_chat_message_appeals_status
        CHECK (appeal_status IN ('PENDING', 'ACCEPTED', 'REJECTED'))
);

CREATE INDEX idx_chat_message_appeals_course_status
    ON chat_message_appeals (course_id, appeal_status);

CREATE INDEX idx_chat_message_appeals_message_id
    ON chat_message_appeals (message_id);
