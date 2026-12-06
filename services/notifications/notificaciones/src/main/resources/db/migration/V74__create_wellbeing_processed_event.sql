-- Migration: V72__create_wellbeing_processed_event.sql
-- Description: Dedicated idempotency table for the wellbeing consumers. The shared processed_events
-- table keys only by event_id, so when two consumer groups read the same event (for example the bell
-- consumer and wellbeing on challenges.events) the first one to commit suppresses the other. Keeping
-- wellbeing rows here makes both consumers independent, exactly like the chat projection already does
-- with chat_course_processed_event.

CREATE TABLE wellbeing_processed_event (
    event_id UUID PRIMARY KEY,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_wellbeing_processed_event_processed_at ON wellbeing_processed_event (processed_at);
