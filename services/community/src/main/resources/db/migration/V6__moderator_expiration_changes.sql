-- V6: audit of the changes made to the expiration of a student moderator assignment.
-- PATCH /cohorts/{id}/moderators/{studentUserId} moves expires_at without revoking and designating
-- again, so cohort_moderator_assignments keeps a single row; this table records who moved it, when,
-- and the previous and the new value. V1 to V3 are frozen.

CREATE TABLE moderator_expiration_changes (
    id UUID PRIMARY KEY,
    assignment_id UUID NOT NULL REFERENCES cohort_moderator_assignments(id) ON DELETE CASCADE,
    cohort_id UUID NOT NULL REFERENCES cohort_communities(cohort_id) ON DELETE CASCADE,
    changed_by_user_id UUID NOT NULL,
    changed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    previous_expires_at TIMESTAMP WITH TIME ZONE NULL,   -- NULL: the assignment was indefinite
    new_expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_moderator_expiration_changes_cohort ON moderator_expiration_changes(cohort_id, changed_at);
