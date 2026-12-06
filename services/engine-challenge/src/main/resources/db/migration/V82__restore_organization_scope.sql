-- Re-adopt the organization scope removed by V80, with no implicit tenant assignment.
ALTER TABLE challenge ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE attempt ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE challenge_progress ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE challenge_copy_operation ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE outbox_event ADD COLUMN organization_id UUID NOT NULL;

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
