-- The professor chooses retries up to the current PAR-13 value. Backoffice
-- accepts any positive integer for that ceiling, so the database must not
-- retain the original fixed maximum of three.
ALTER TABLE challenge_version
    DROP CONSTRAINT chk_challenge_version_retries;

ALTER TABLE challenge_version
    ADD CONSTRAINT chk_challenge_version_retries CHECK (retries >= 0);
