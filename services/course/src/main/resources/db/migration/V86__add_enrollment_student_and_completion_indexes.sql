CREATE INDEX idx_enrollment_student
    ON enrollment (student_id)
    WHERE is_active = TRUE;

CREATE INDEX idx_student_activity_completion_enrollment
    ON student_activity_completion (enrollment_id)
    WHERE is_active = TRUE;
