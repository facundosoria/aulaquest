-- #302: per-node custom parameters reported by the Roadmap gate when an attempt opens.
-- The overrides are frozen on the attempt, exactly like the pinned version, so a later
-- node reconfiguration never rewrites an attempt that is already running.
-- NULL means "no override": the pinned challenge version stays in charge, which is the
-- behavior every attempt opened before this migration keeps.
ALTER TABLE attempt
    ADD COLUMN node_time_limit_minutes INTEGER NULL,
    ADD COLUMN node_allowed_retries INTEGER NULL,
    ADD COLUMN node_allowed_item_types VARCHAR(500) NULL,
    ADD COLUMN node_exam_mode BOOLEAN NOT NULL DEFAULT FALSE;
