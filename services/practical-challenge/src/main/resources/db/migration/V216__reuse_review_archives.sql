-- Reuses one verified archive per frozen submission: the ZIP only depends on the commit and on the
-- archive policy, so a second review code for the same submission does not rebuild it from Git.
ALTER TABLE assessment_review_archives
    ADD COLUMN attempt_id varchar(36),
    ADD COLUMN submitted_sha varchar(40),
    ADD COLUMN policy_version integer NOT NULL DEFAULT 1;

CREATE INDEX idx_review_archive_reuse
    ON assessment_review_archives (attempt_id, submitted_sha, policy_version);
