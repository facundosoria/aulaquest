-- V214 per-challenge assistant usage budget (turns per attempt).
--
-- Additive and nullable: no default, no backfill. A NULL limit means unlimited, so every existing challenge and
-- attempt keeps today's behavior. Only turns are configurable: steps are counted as a metric and have no per-attempt
-- cap. The attempt copies the limit when it opens (the same pattern as V202), so editing
-- the challenge never changes an attempt that is already open. assistant_steps.starts_turn marks the step that starts
-- a student turn (the first counted step of a turn_id inside the attempt); it is written only for attempts that
-- froze a budget. Every other row stays NULL and is not counted
-- as a turn (the usage view takes the turns of those attempts from the evidence).
ALTER TABLE practical_challenges
    ADD COLUMN assistant_max_turns INTEGER CHECK (assistant_max_turns IS NULL OR assistant_max_turns > 0),
    ADD COLUMN assistant_budget_updated_at TIMESTAMPTZ,
    ADD COLUMN assistant_budget_updated_by VARCHAR(255);

ALTER TABLE attempts
    ADD COLUMN assistant_max_turns INTEGER CHECK (assistant_max_turns IS NULL OR assistant_max_turns > 0);

ALTER TABLE assistant_steps
    ADD COLUMN starts_turn BOOLEAN;

-- Serves the budget counters (attempt_id prefix) and the lookup of a turn inside an attempt.
CREATE INDEX idx_assistant_steps_attempt_turn ON assistant_steps (attempt_id, turn_id);
