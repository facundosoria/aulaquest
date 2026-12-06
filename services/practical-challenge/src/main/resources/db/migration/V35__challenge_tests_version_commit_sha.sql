-- Commit of the test branch of the challenge template that the last template save produced.
-- The sandbox runs the tests pinned to this sha, not to the head of the main branch.
ALTER TABLE practical_challenges ADD COLUMN tests_version_commit_sha VARCHAR(40);
