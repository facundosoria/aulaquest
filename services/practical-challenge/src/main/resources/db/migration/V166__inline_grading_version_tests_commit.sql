-- The answer key of an inline challenge lives on the tests branch, so the main commit alone does not
-- identify the grading version: a key saved without touching main (an SQL answer file added to an
-- existing key, for instance) changed only the tests commit and kept the old version, with its old
-- key, for every new attempt. The tests commit is now part of the identity, so that save gets a
-- version of its own and the attempt opens where the new key says.
--
-- Rows created before this migration keep a null tests commit. A null never matches the lookup, so
-- the first attempt after deploying reads the key again and creates a version identified by both
-- commits. Attempts already started keep their pinned version, as always.
--
-- The number is 166 on purpose: V164 and V165 belong to the asynchronous attempt provisioning that
-- lands before this change, and Flyway rejects two scripts claiming the same version.
ALTER TABLE inline_grading_versions ADD COLUMN tests_commit_sha varchar(40);

ALTER TABLE inline_grading_versions DROP CONSTRAINT uq_inline_grading_version;

ALTER TABLE inline_grading_versions
    ADD CONSTRAINT uq_inline_grading_version
    UNIQUE (practical_challenge_id, template_commit_sha, tests_commit_sha);

-- Postgres compares NULLs as distinct, so the constraint above does not enforce "one version per
-- (challenge, main commit)" for the rows created before the column existed. The partial index keeps
-- that rule for them, so the lookup that ignores the tests commit stays single-valued instead of
-- failing on a duplicate once it returns more than one row.
CREATE UNIQUE INDEX uq_inline_grading_version_legacy
    ON inline_grading_versions (practical_challenge_id, template_commit_sha)
    WHERE tests_commit_sha IS NULL;
