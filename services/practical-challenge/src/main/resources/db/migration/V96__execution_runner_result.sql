-- Durable raw runner outcome of a finished execution.
-- Plan criteria are evaluated after the delivery is frozen, and the derived dimension
-- evidence cannot reconstruct per-case results. The column stays null for history.
ALTER TABLE executions ADD COLUMN runner_result TEXT;
