-- How many times the worker tried to authorize, on behalf of the professor who asked for a retest batch, the AI
-- reinference of an item that could not be authorized (missing plan facts or evidence, a seed mismatch), and when
-- it may try again. The worker backs off between attempts and gives up at a ceiling, so a permanently failing item
-- is not retried on every pass forever. The manual route of the professor ignores both columns.
-- Additive only: the counter has a default and the instant is nullable, so existing rows stay eligible.
ALTER TABLE challenge_retest_items ADD COLUMN ai_authorization_attempts integer NOT NULL DEFAULT 0;
ALTER TABLE challenge_retest_items ADD COLUMN ai_authorization_next_at timestamptz;
