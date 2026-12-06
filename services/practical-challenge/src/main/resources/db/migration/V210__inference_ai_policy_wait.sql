-- V210 an inference the peer holds by policy keeps its cause and its limit.
--
-- The peer can hold a plan operation in WAITING because no AI may run it (teacher key unavailable, function
-- off). The external recovery must not count that wait against its maximum external age: its limit is the
-- instant the peer reported. Both columns are null for every operation not held by policy, so no row is
-- rewritten and the behavior of existing rows does not change.

ALTER TABLE llm_grading_inferences
    ADD COLUMN ai_wait_reason varchar(40),
    ADD COLUMN ai_hold_until timestamptz;
