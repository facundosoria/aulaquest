-- Availability deduplication belongs to the organization processing the enrollment.
ALTER TABLE student_mandatory_availability ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE student_mandatory_availability DROP CONSTRAINT uq_student_mandatory_availability;
ALTER TABLE student_mandatory_availability ADD CONSTRAINT uq_student_mandatory_availability
    UNIQUE (organization_id, course_cohort_id, student_id);
