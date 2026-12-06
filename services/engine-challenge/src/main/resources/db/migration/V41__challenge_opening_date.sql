-- Opening date of a challenge: the instant from which learners may open attempts.
-- NULL keeps the previous behavior (it opens as soon as it is published). It belongs to
-- the challenge identity, not to the academic version, so changing it never creates a
-- version. opening_retry_at is only used by the opening sweep: a due draft that is not
-- ready (content unconfirmed) waits there so it cannot hold back the ready ones; the
-- opening date itself is never rewritten. Never edit this file; add a new migration for
-- corrections.
ALTER TABLE challenge ADD COLUMN opens_at TIMESTAMP NULL;
ALTER TABLE challenge ADD COLUMN opening_retry_at TIMESTAMP NULL;

-- Lets the opening scheduler find drafts that are due without scanning the table.
CREATE INDEX idx_challenge_draft_opens_at ON challenge (opens_at)
    WHERE status = 'DRAFT' AND opens_at IS NOT NULL;
