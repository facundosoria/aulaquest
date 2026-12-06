-- Adds lease, retry metadata, and a partial index for pending records to chat_moderation_outbox.
-- Resolves [RES-01]: race condition and message duplication during concurrent worker polling.
ALTER TABLE chat_moderation_outbox ADD COLUMN next_attempt_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE chat_moderation_outbox ADD COLUMN last_error VARCHAR(500);

-- Existing records are due immediately.
UPDATE chat_moderation_outbox SET next_attempt_at = created_at WHERE next_attempt_at IS NULL;

ALTER TABLE chat_moderation_outbox ALTER COLUMN next_attempt_at SET NOT NULL;

-- Partial index for fast, non-blocking claim queries on pending rows.
CREATE INDEX idx_chat_moderation_outbox_pending
    ON chat_moderation_outbox (next_attempt_at, created_at)
    WHERE status = 'PENDING';
