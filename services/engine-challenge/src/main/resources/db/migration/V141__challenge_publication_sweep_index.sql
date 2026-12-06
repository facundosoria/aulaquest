-- Match the publication sweep including drafts without an opening date.
-- Keeping status in the key also supports prepared statements with a status parameter.
CREATE INDEX idx_challenge_publication_sweep
    ON challenge (status, (COALESCE(opening_retry_at, created_at)))
    WHERE auto_publish = true;
