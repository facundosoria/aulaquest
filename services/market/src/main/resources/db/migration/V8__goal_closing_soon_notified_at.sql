-- US-9479 T03 (Taiga #9561): Add closing_soon_notified_at column to goal table.

ALTER TABLE goal ADD COLUMN IF NOT EXISTS closing_soon_notified_at TIMESTAMP WITHOUT TIME ZONE;
