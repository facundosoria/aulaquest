-- Backfill due_date from closes_at for AFTER_CLOSE visibility before dropping columns
UPDATE challenge_version
   SET due_date = closes_at AT TIME ZONE 'America/Argentina/Buenos_Aires'
 WHERE results_visibility = 'AFTER_CLOSE' AND due_date IS NULL AND closes_at IS NOT NULL;

-- Remove obsolete challenge version availability window, recovery, life policy and visibility settings.
ALTER TABLE challenge_version DROP COLUMN opens_at;
ALTER TABLE challenge_version DROP COLUMN closes_at;
ALTER TABLE challenge_version DROP COLUMN recovery_allowed;
ALTER TABLE challenge_version DROP COLUMN life_at_stake_policy;
ALTER TABLE challenge_version DROP COLUMN visible_before_open;
