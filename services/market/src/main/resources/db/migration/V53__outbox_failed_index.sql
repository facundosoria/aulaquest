-- market.outbox.failed counts the rows left failed and not retired (failed = TRUE AND processed = FALSE), grouped by
-- aggregate_type. Without an index that was a scan of a table that is never purged on every refresh. Partial: it only
-- holds the failed, unretired rows, so it stays tiny however large the table grows. Both flags are literals in the
-- query (a bind parameter would defeat the partial-index implication). Plain CREATE INDEX blocks inserts while it
-- builds; above ~500,000 rows ship it as a non-transactional CONCURRENTLY migration instead (see the runbook).
CREATE INDEX idx_outbox_events_failed ON outbox_events (aggregate_type, created_at) WHERE failed = TRUE AND processed = FALSE;
