-- Migration: V124__create_chat_moderation_processed_event.sql
-- Description: Dedicated idempotency table for the chat moderation consumer.
-- Separates chat moderation idempotency from the shared processed_events table.

CREATE TABLE chat_moderation_processed_event (
    event_id UUID PRIMARY KEY,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_chat_moderation_processed_event_processed_at ON chat_moderation_processed_event (processed_at);
