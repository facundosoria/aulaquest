-- Migration: V123__create_chat_roster_processed_event.sql
-- Description: Dedicated idempotency table for the chat course roster consumer.
-- Separates course roster idempotency from other consumers on courses.events.

CREATE TABLE chat_roster_processed_event (
    event_id UUID PRIMARY KEY,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_chat_roster_processed_event_processed_at ON chat_roster_processed_event (processed_at);
