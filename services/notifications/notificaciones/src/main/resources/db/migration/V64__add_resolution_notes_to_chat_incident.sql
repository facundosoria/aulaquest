-- Migration: V64__add_resolution_notes_to_chat_incident.sql
-- Description: Adds resolution_notes column to chat_incident (HU 5/3 - T05).

ALTER TABLE chat_incident
    ADD COLUMN IF NOT EXISTS resolution_notes VARCHAR(500);
