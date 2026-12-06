-- Migration: V87__add_parent_course_and_cohort_name_to_course_projection.sql
-- Description: Adds parent_course_id and cohort_name to course_projection (L2 / Santoro requirement).

ALTER TABLE course_projection
    ADD COLUMN parent_course_id UUID,
    ADD COLUMN cohort_name VARCHAR(100);

CREATE INDEX idx_course_projection_parent_course ON course_projection (parent_course_id);
