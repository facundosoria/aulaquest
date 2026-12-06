-- V78 was applied in some environments and must remain in Flyway history.
-- This forward migration returns the empty-database schema to its prior shape.

DROP INDEX IF EXISTS idx_challenge_organization_author_status;
DROP INDEX IF EXISTS idx_attempt_organization_course_status;
DROP INDEX IF EXISTS idx_attempt_organization_student_challenge;
DROP INDEX IF EXISTS idx_challenge_progress_organization_course_student;
DROP INDEX IF EXISTS idx_copy_operation_organization_requester;
DROP INDEX IF EXISTS idx_outbox_event_organization_status_created;

ALTER TABLE challenge DROP COLUMN organization_id;
ALTER TABLE attempt DROP COLUMN organization_id;
ALTER TABLE challenge_progress DROP COLUMN organization_id;
ALTER TABLE challenge_copy_operation DROP COLUMN organization_id;
ALTER TABLE outbox_event DROP COLUMN organization_id;
