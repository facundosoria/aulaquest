-- Migration: V69__add_decision_columns_to_chat_retention_batch.sql
-- Description: Adds resolution decision audit columns to chat_retention_batch (HU 5/5 - T02, RF-NFR-10).

ALTER TABLE chat_retention_batch
    ADD COLUMN IF NOT EXISTS decided_by UUID,
    ADD COLUMN IF NOT EXISTS decided_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS decision VARCHAR(50),
    ADD COLUMN IF NOT EXISTS reason VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS new_retention_until TIMESTAMP WITH TIME ZONE;
