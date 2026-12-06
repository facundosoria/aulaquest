-- Verified facts only; no teacher solution content and no backfill for legacy attempts.
CREATE TABLE attempt_template_bindings (
    attempt_id varchar(36) NOT NULL PRIMARY KEY REFERENCES attempts(attempt_id),
    template_repository varchar(2048) NOT NULL,
    template_commit_sha varchar(40) NOT NULL,
    workspace_commit_sha varchar(40) NOT NULL,
    tree_sha varchar(40) NOT NULL,
    statement_hash varchar(64) NOT NULL,
    reference_revision_id uuid REFERENCES reference_solution_revisions(revision_id),
    verified_at timestamp(6) with time zone NOT NULL
);
