-- Why an item of a retest batch failed or was left out, for the professor and the logs.
-- Nullable: most items never fail. Bounded by the application to 500 characters.
ALTER TABLE challenge_retest_items ADD COLUMN failure_detail VARCHAR(500);
