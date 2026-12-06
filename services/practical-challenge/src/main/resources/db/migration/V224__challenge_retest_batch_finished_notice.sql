-- When the professor who asked for a retest batch was told that it finished. The worker announces a finished,
-- still unconfirmed batch exactly once: it sets this instant with a conditional update in the same transaction
-- that queues the event. Additive and nullable: existing batches stay unannounced until they finish.
ALTER TABLE challenge_retest_batches ADD COLUMN finished_notified_at timestamptz;
