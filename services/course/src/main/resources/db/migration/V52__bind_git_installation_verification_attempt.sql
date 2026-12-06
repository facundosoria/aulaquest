-- Bind the first verification attempt before remote verification, so a failed
-- terminal cancellation cannot allow the same state to verify a different ID.
ALTER TABLE cohort_git_installation_flow
    ADD COLUMN verification_installation_id BIGINT
        CHECK (verification_installation_id IS NULL OR verification_installation_id > 0);
