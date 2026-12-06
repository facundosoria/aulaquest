-- V23: archived_by_admin, true while the community is READ_ONLY because an administrator archived it.
-- The admin archive is reversible and records no resolution release (D18). When the course later archives the
-- cohort (COURSE_COHORT_ARCHIVED), this flag tells that community apart from one that was already archived by the
-- course or provisioned as READ_ONLY, so only the former records its releases and sends the #206 notice.
-- Existing rows default to false: communities archived before this column keep staying silent.
ALTER TABLE cohort_communities ADD COLUMN archived_by_admin BOOLEAN NOT NULL DEFAULT FALSE;
