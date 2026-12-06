-- Organization of every row the engine owns (Identity multi-organization base, HU-45).
-- Every owning table gets a required organization_id immediately. A writer that omits
-- it fails instead of assigning a tenant implicitly. This migration requires an empty
-- database because the columns have no backfill or default.
-- Child tables (challenge_version, practical_content_receipt, attempt_result, receipts,
-- AI evaluations, liquidations and reversals) inherit the organization of their parent
-- and get no column of their own. Unique keys stay global: they are built from global
-- UUIDs, and an account belongs to a single organization.
-- Numbered V78: develop already holds up to V77.
ALTER TABLE challenge ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE attempt ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE challenge_progress ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE challenge_copy_operation ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE outbox_event ADD COLUMN organization_id UUID NOT NULL;

-- Every person-facing read filters by organization before paging or counting.
-- The marketplace listing crosses organizations on purpose and keeps
-- idx_challenge_active_sharing.
CREATE INDEX idx_challenge_organization_author_status
    ON challenge (organization_id, author_id, status);
CREATE INDEX idx_attempt_organization_course_status
    ON attempt (organization_id, course_id, status);
CREATE INDEX idx_attempt_organization_student_challenge
    ON attempt (organization_id, student_id, challenge_id);
CREATE INDEX idx_challenge_progress_organization_course_student
    ON challenge_progress (organization_id, course_id, student_id);
CREATE INDEX idx_copy_operation_organization_requester
    ON challenge_copy_operation (organization_id, requester_id);
CREATE INDEX idx_outbox_event_organization_status_created
    ON outbox_event (organization_id, status, created_at);
