-- US-9476 T03 (Taiga #9549): Add cancel_pending flag to goal table.
-- Flags collective goals whose course cohort was archived while settling or forfeiting (D24).
ALTER TABLE goal
    ADD COLUMN IF NOT EXISTS cancel_pending BOOLEAN NOT NULL DEFAULT FALSE;
