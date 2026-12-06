-- The preview snapshot is registered and committed before the sandbox handoff,
-- so the read-token authorization can resolve the exact preview resource.
ALTER TABLE bug_fix_previews ADD COLUMN snapshot_repo varchar(255);
ALTER TABLE bug_fix_previews ADD COLUMN snapshot_sha varchar(40);

ALTER TABLE refactoring_previews ADD COLUMN snapshot_repo varchar(255);
ALTER TABLE refactoring_previews ADD COLUMN snapshot_sha varchar(40);

CREATE INDEX ix_bug_fix_preview_snapshot ON bug_fix_previews (snapshot_repo, snapshot_sha);
CREATE INDEX ix_refactoring_preview_snapshot ON refactoring_previews (snapshot_repo, snapshot_sha);
