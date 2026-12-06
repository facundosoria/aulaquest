-- US-9477 T03 (Taiga #9553): Add processed_at to outbox_events to track delivery timestamp for retry window.

ALTER TABLE outbox_events ADD COLUMN IF NOT EXISTS processed_at TIMESTAMP(6) WITH TIME ZONE;
