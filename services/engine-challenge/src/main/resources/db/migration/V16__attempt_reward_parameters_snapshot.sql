-- Freeze the Backoffice reward parameters used by each new attempt.
-- Nullable for attempts created before this migration; those use the explicit
-- legacy compatibility snapshot when they are corrected.
ALTER TABLE attempt ADD COLUMN reward_parameters_snapshot TEXT;
