-- V9 attempt requested reference: Motor may resolve a course id and a template
-- commit sha on its own side and send them when it requests an attempt to open.
-- GitHub's template generate call cannot pin a ref (see
-- GitHubProviderAdapter#createTemplateRepository), so this module still always
-- resolves the base template from the challenge's own courseId/versionCommitSha.
-- These two columns only record what was requested, as-is, so the caller can
-- compare them against the versionCommitSha this service answers back
-- (AttemptResponse/AttemptProvisioningStatusResponse) and detect drift on its
-- own side. Both are nullable: an attempt opened without them carries neither.
-- This script only runs in the prod profile (Flyway enabled), while dev/tests
-- keep Hibernate ddl-auto against H2.

ALTER TABLE attempts ADD COLUMN requested_course_id varchar(36);
ALTER TABLE attempts ADD COLUMN requested_template_commit_sha varchar(40);
