-- G09-HU09: outbox publication guard — at most one active Attempt closure event,
-- plus optional columns for publisher retry/control.

CREATE UNIQUE INDEX uq_outbox_event_attempt_active
    ON outbox_event (aggregate_type, aggregate_id)
    WHERE aggregate_type = 'Attempt' AND deleted_at IS NULL;

ALTER TABLE outbox_event ADD COLUMN IF NOT EXISTS publishing_started_at TIMESTAMP NULL;
ALTER TABLE outbox_event ADD COLUMN IF NOT EXISTS attempt_count INT DEFAULT 0;
ALTER TABLE outbox_event ADD COLUMN IF NOT EXISTS last_error TEXT NULL;
