-- Migration: V50__create_course_retention_processed_event.sql
-- Description: Idempotency table for course archived retention start events (HU 5/2 - T03).

CREATE TABLE IF NOT EXISTS chat_course_retention_processed_event (
    event_id UUID PRIMARY KEY,
    course_id UUID NOT NULL,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_chat_course_retention_processed_event_course
    ON chat_course_retention_processed_event (course_id);
