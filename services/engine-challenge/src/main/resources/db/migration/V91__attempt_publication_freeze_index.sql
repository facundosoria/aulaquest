-- Index for the FK added by V89: deleting or joining on a journal row must not scan attempt.
-- Partial, because every attempt opened without a frozen publication keeps NULL.
CREATE INDEX idx_attempt_publication_freeze
    ON attempt (publication_freeze_id) WHERE publication_freeze_id IS NOT NULL;
