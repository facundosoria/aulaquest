-- A challenge may belong to a course cohort. Nullable and additive: existing challenges keep NULL,
-- which means they belong only to their author. The value is set at creation and never updated.
ALTER TABLE challenge ADD COLUMN course_cohort_id VARCHAR(36);

-- Courses ownership lookups are scoped by organization first, as in the other challenge indexes.
CREATE INDEX idx_challenge_organization_course_cohort
    ON challenge (organization_id, course_cohort_id);
