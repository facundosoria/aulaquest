-- V30 deadline freeze (SES-015, SES-016): the deadline job freezes an attempt that was not
-- submitted. freeze_mode marks that freeze (AUTO_DEADLINE) so the attempt close reports
-- EXPIRED instead of SUBMIT; it stays null for a freeze made by a submit. freeze_head_source
-- records where the frozen sha came from (provider head, cached head or none) for the audit.
-- The partial index serves the job: the attempts whose deadline passed and are not frozen.
-- This script only runs in the prod profile (Flyway enabled), while dev/tests keep Hibernate
-- ddl-auto against H2.

ALTER TABLE attempts ADD COLUMN freeze_mode varchar(32);
ALTER TABLE attempts ADD COLUMN freeze_head_source varchar(32);

CREATE INDEX idx_attempts_open_deadline ON attempts (deadline, attempt_id)
    WHERE submission_datetime IS NULL AND deadline IS NOT NULL;
