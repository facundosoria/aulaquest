-- A student has started an attempt on a node: recorded when the motor gate approves an attempt
-- (any attempt: still open, closed or approved). It freezes the AI settings of the node
-- (PATCH /nodes/{id}/ai answers 409 node.ai-locked). One row per (node, student), written once.
-- Attempts opened before this migration are not recorded here; closed ones still lock the node
-- through xp_movement / completed_node.
CREATE TABLE node_attempt_started (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    course_cohort_id UUID NOT NULL,
    node_id UUID NOT NULL,
    student_id UUID NOT NULL,
    first_seen_at TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_node_attempt_started_node_student UNIQUE (node_id, student_id)
);

CREATE INDEX ix_node_attempt_started_organization_cohort ON node_attempt_started (organization_id, course_cohort_id);
