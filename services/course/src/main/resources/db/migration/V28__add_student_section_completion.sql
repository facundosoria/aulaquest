-- Manual completion chosen by a student for a section or subsection. A row is
-- retained on unmarking (is_active = false) so completion history remains
-- auditable and a later mark can reactivate the same unique pair.
CREATE TABLE student_section_completion (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_section_id UUID NOT NULL REFERENCES course_section(id),
    enrollment_id UUID NOT NULL REFERENCES enrollment(id),
    completion_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uq_student_section_completion UNIQUE (course_section_id, enrollment_id)
);

CREATE INDEX idx_student_section_completion_enrollment
    ON student_section_completion (enrollment_id)
    WHERE is_active = TRUE;
