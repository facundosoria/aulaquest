-- The score scale goes up to 1000 (business rule confirmed in the PR #508 review):
-- a perfect result on that scale needs 1000.00 and thresholds above 100 must be storable.
ALTER TABLE attempt_result ALTER COLUMN score TYPE NUMERIC(6,2);

ALTER TABLE challenge_version DROP CONSTRAINT chk_challenge_version_threshold;
ALTER TABLE challenge_version
    ADD CONSTRAINT chk_challenge_version_threshold CHECK (approval_threshold BETWEEN 0 AND 1000);
