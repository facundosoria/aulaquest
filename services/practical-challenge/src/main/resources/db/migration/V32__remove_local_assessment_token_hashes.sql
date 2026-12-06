-- Users issues the assessment JWT; the service keeps the device/session state but no local token hashes.
DROP INDEX IF EXISTS idx_session_previous_token_hash;

ALTER TABLE assessment_sessions DROP CONSTRAINT IF EXISTS uq_session_token_hash;
ALTER TABLE assessment_sessions DROP COLUMN IF EXISTS token_hash;
ALTER TABLE assessment_sessions DROP COLUMN IF EXISTS previous_token_hash;
ALTER TABLE assessment_sessions DROP COLUMN IF EXISTS previous_token_valid_until;
