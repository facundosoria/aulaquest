-- Migration: V122__create_ia_governance_processed_event.sql
-- Description: Dedicated idempotency table for the IA governance consumers. The shared processed_events
-- table keys only by event_id, so two consumer groups reading the same event would suppress each other.
-- Keeping IA governance rows here makes it independent, matching chat_course_processed_event and wellbeing_processed_event.

CREATE TABLE ia_governance_processed_event (
    event_id UUID PRIMARY KEY,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_ia_governance_processed_event_processed_at ON ia_governance_processed_event (processed_at);
