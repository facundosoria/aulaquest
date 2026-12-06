-- The outbox relay reads the pending rows every tick ordered by (created_at, id). Without an index that was a full
-- scan plus sort of a table that is never purged (goal recovery reads processed rows). Partial: it only holds the
-- pending rows, so it stays small however large the table grows.
CREATE INDEX idx_outbox_events_pending ON outbox_events (created_at, id) WHERE processed = FALSE AND failed = FALSE;
