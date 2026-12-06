-- Migration: V48__create_course_purge_processed_event.sql
-- Description: Idempotency table for course archived purge events (HU 5/1 - T02, BR-03).

CREATE TABLE IF NOT EXISTS chat_course_purge_processed_event (
    event_id UUID PRIMARY KEY,
    course_id UUID NOT NULL,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_chat_course_purge_processed_event_course
    ON chat_course_purge_processed_event (course_id);
