-- US-9479 T03 (Taiga #9561): add closing_soon_notified_at to goal table.
BEGIN;
ALTER TABLE goal ADD COLUMN IF NOT EXISTS closing_soon_notified_at TIMESTAMP WITHOUT TIME ZONE;
COMMIT;
