-- US-9477 T03 (Taiga #9553): Add processed_at to outbox_events to track delivery timestamp for retry window.
-- Manual equivalent of db/migration/V10__outbox_processed_at.sql for databases not managed by Flyway.
BEGIN;
ALTER TABLE outbox_events ADD COLUMN IF NOT EXISTS processed_at TIMESTAMP(6) WITH TIME ZONE;
COMMIT;
