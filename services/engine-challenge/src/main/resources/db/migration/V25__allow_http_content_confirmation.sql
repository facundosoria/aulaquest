-- A positive authoritative GET can confirm content even when its one-time Kafka event was lost.
-- A later event attaches its real event ID to the same receipt.
ALTER TABLE practical_content_receipt ALTER COLUMN event_id DROP NOT NULL;
