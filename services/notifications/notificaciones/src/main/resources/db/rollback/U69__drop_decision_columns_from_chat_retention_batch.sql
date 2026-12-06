-- Undo migration: U69__drop_decision_columns_from_chat_retention_batch.sql
-- Description: Drops resolution decision audit columns from chat_retention_batch (HU 5/5 - T02, RF-NFR-10).

ALTER TABLE chat_retention_batch
    DROP COLUMN IF EXISTS decided_by,
    DROP COLUMN IF EXISTS decided_at,
    DROP COLUMN IF EXISTS decision,
    DROP COLUMN IF EXISTS reason,
    DROP COLUMN IF EXISTS new_retention_until;
