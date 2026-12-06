-- Migration: V34__add_appeal_resolution_columns.sql
-- Description: Adds resolution attributes and audit trail to chat_message_appeals (HU 4/7 - T01).
--
-- Adds:
--   - resolution_status (VARCHAR(50), DEFAULT 'PENDING') with CHECK constraint
--   - resolution_comment (VARCHAR(500)) for mandatory pedagogical feedback
--   - resolved_by_id (UUID) identifier of the instructor or administrator
--   - resolved_at (TIMESTAMP WITH TIME ZONE) UTC timestamp of the verdict
-- Indexes:
--   - idx_chat_message_appeals_course_res_status on (course_id, resolution_status)
--   - idx_chat_message_appeals_resolved_by_at on (resolved_by_id, resolved_at)

ALTER TABLE chat_message_appeals
    ADD COLUMN resolution_status VARCHAR(50) NOT NULL DEFAULT 'PENDING',
    ADD COLUMN resolution_comment VARCHAR(500),
    ADD COLUMN resolved_by_id UUID,
    ADD COLUMN resolved_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE chat_message_appeals
    ADD CONSTRAINT ck_chat_message_appeals_resolution_status
        CHECK (resolution_status IN ('PENDING', 'ACCEPTED', 'REJECTED'));

CREATE INDEX idx_chat_message_appeals_course_res_status
    ON chat_message_appeals (course_id, resolution_status);

CREATE INDEX idx_chat_message_appeals_resolved_by_at
    ON chat_message_appeals (resolved_by_id, resolved_at);
