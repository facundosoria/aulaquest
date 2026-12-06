-- Retire teacher marketplace sharing, comments, and copy operations.

-- 1. Remove unfinished marketplace copy drafts (status <> 'COMPLETED') and their dependent rows.
-- Note: attempt and challenge_progress are not deleted because unfinished copy drafts could
-- never be published or attempted (blocked by AttemptOpeningService and ChallengePublicationTransactions).
CREATE TEMP TABLE tmp_unfinished_copy_challenges ON COMMIT DROP AS
SELECT destination_challenge_id AS id
FROM challenge_copy_operation
WHERE status <> 'COMPLETED';

DELETE FROM challenge_copy_operation
WHERE destination_challenge_id IN (SELECT id FROM tmp_unfinished_copy_challenges);

DELETE FROM challenge_comment
WHERE challenge_id IN (SELECT id FROM tmp_unfinished_copy_challenges);

DELETE FROM challenge_publication_revision
WHERE challenge_id IN (SELECT id FROM tmp_unfinished_copy_challenges);

DELETE FROM challenge_version
WHERE challenge_id IN (SELECT id FROM tmp_unfinished_copy_challenges);

DELETE FROM challenge
WHERE id IN (SELECT id FROM tmp_unfinished_copy_challenges);

-- 2. Drop retired marketplace tables.
DROP TABLE IF EXISTS challenge_comment;
DROP TABLE IF EXISTS challenge_copy_operation;

-- 3. Drop retired marketplace constraints, index, and columns from challenge.
ALTER TABLE challenge
    DROP CONSTRAINT IF EXISTS chk_challenge_catalog_visibility,
    DROP CONSTRAINT IF EXISTS chk_challenge_sharing_instant;

DROP INDEX IF EXISTS idx_challenge_active_sharing;

ALTER TABLE challenge
    DROP COLUMN IF EXISTS sharing_id,
    DROP COLUMN IF EXISTS shared_at,
    DROP COLUMN IF EXISTS shared_version_id,
    DROP COLUMN IF EXISTS shared_content_id,
    DROP COLUMN IF EXISTS shared_content_revision,
    DROP COLUMN IF EXISTS source_challenge_id,
    DROP COLUMN IF EXISTS source_version,
    DROP COLUMN IF EXISTS catalog_visibility;
