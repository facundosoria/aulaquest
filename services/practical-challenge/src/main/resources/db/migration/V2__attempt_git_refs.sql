-- V2 git refs: this module owns the (repository, branch, head) relation of an
-- attempt. An attempt keeps two refs: the head, which moves on every save with
-- the commit sha the provider returns, and the submission, which never moves
-- once it is written, so the evaluation always runs the delivered commit. The
-- prototype draft table disappears with this module: student code is versioned
-- in the Git provider and is never persisted in this database.
-- This script only runs in the prod profile (Flyway enabled), while dev/tests
-- keep Hibernate ddl-auto against H2.

ALTER TABLE attempts ADD COLUMN head_sha varchar(40);
ALTER TABLE attempts ADD COLUMN submitted_sha varchar(40);
ALTER TABLE practical_challenges ADD COLUMN course_id varchar(36);
ALTER TABLE challenge_types ADD COLUMN template_repository_url varchar(255);
ALTER TABLE challenge_types ADD COLUMN template_version_commit_sha varchar(40);
DROP TABLE attempt_drafts;
