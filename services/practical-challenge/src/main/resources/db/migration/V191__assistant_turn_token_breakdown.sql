-- The assistant turn counters kept one token total, so AI_TURN_FINISHED could not tell the prompt from the
-- completion. The breakdown is summed per step next to the total (which stays the counter of the turn cap).
-- Rows of turns that ran before this migration keep 0 in all three: their events fall back to the total.

ALTER TABLE assistant_turns ADD COLUMN prompt_tokens bigint NOT NULL DEFAULT 0;
ALTER TABLE assistant_turns ADD COLUMN completion_tokens bigint NOT NULL DEFAULT 0;
ALTER TABLE assistant_turns ADD COLUMN cached_tokens bigint NOT NULL DEFAULT 0;
