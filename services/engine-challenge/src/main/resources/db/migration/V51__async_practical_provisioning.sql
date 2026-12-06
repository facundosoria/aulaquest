-- Asynchronous practical provisioning (engine#293).
--
-- counts_toward_budget is nullable on purpose: rows written before this migration keep
-- NULL and retain the historical retry-budget behavior. FALSE marks an attempt that was
-- never activated, a state that persists after a failed provisioning; TRUE marks an
-- activated attempt. No backfill is applied.
ALTER TABLE attempt
    ADD COLUMN counts_toward_budget BOOLEAN NULL;

ALTER TABLE attempt
    ADD COLUMN provisioning_requested_at TIMESTAMP NULL;

ALTER TABLE attempt
    ADD COLUMN reservation_confirmed_at TIMESTAMP NULL;

-- Exact Tema 05 workspace deadline preserved for asynchronous replay.
ALTER TABLE attempt
    ADD COLUMN workspace_deadline TIMESTAMP WITH TIME ZONE NULL;

-- Sweep candidates: pending asynchronous attempts still awaiting activation.
CREATE INDEX idx_attempt_async_provisioning_candidates
    ON attempt (id)
    WHERE status = 'PROVISIONING' AND counts_toward_budget = FALSE AND deleted_at IS NULL;
