-- A preview keeps the identity of the saved starter so its comparison can find the frozen
-- baseline by source hash and rubric style checks after the transient source files are erased.
-- Additive and nullable: previews written before this migration keep the commit-based lookup.
ALTER TABLE refactoring_previews ADD COLUMN source_hash varchar(64);
ALTER TABLE refactoring_previews ADD COLUMN style_checks varchar(255);

CREATE INDEX ix_refactoring_preview_source
    ON refactoring_previews (challenge_id, source_hash, tests_commit_sha);
