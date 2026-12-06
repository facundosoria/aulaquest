-- V18: a user that hits app.agent-notes.max-per-user-thread-hour keeps a visible note (issue 248).
-- The service stores a LIMITED note flagged is_rate_limited, publishes no event to llm-service and
-- leaves those notes out of the per-user count, so a user that keeps mentioning is not blocked forever.
-- Notes that llm-service marks LIMITED (QUOTA_EXCEEDED, LOOP_SUSPECTED) keep is_rate_limited = false.

ALTER TABLE post_agent_notes ADD COLUMN is_rate_limited BOOLEAN NOT NULL DEFAULT FALSE;

-- At most one rate-limited note per mentioning message: a retried request does not pile up notes.
CREATE UNIQUE INDEX uq_agent_notes_one_rate_limited ON post_agent_notes(trigger_id) WHERE is_rate_limited;
