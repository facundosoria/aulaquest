-- Issue #376: a rejected top-up on a HELD contribution used to leave no trace (the row went back to HELD with
-- pending 0 and the reason was only logged). The last rejected increase is now kept, so the student detail can show
-- it. The three columns are filled together on a rejection and cleared when a new increase is requested; they stay
-- NULL for contributions that never had a rejected increase, so no backfill is needed.
ALTER TABLE goal_contribution ADD COLUMN IF NOT EXISTS last_rejected_increase_amount NUMERIC(12,2);
ALTER TABLE goal_contribution ADD COLUMN IF NOT EXISTS last_rejected_increase_reason VARCHAR(100);
ALTER TABLE goal_contribution ADD COLUMN IF NOT EXISTS last_rejected_increase_at TIMESTAMP(6) WITHOUT TIME ZONE;
