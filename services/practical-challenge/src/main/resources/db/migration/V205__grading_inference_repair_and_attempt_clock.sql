-- Repair note of a plan inference whose answer failed the response schema: the sanitized schema violations
-- (one "path: message" per line) are sent with the next attempt, which keeps the retained original prompt intact.
ALTER TABLE llm_grading_inferences ADD COLUMN repair_note text;
-- Start of the current attempt. A retried attempt restarts the external-operation window; null means the
-- first attempt, which is measured from created_at.
ALTER TABLE llm_grading_inferences ADD COLUMN attempt_started_at timestamp with time zone;
