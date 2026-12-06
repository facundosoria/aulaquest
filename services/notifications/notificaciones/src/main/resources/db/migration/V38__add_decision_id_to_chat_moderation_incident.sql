-- Migration: V38__add_decision_id_to_chat_moderation_incident.sql
-- Description: Add decision_id to chat_moderation_incident to track LLM decision reference and support reversals.

ALTER TABLE chat_moderation_incident ADD COLUMN decision_id UUID NULL;
