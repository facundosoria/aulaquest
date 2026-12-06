-- Rollback: U76__drop_parent_course_and_cohort_name_from_course_projection.sql

DROP INDEX IF EXISTS idx_course_projection_parent_course;

ALTER TABLE course_projection
    DROP COLUMN IF EXISTS parent_course_id,
    DROP COLUMN IF EXISTS cohort_name;
