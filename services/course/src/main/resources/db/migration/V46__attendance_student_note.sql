-- General note of the professors about the absences of a student in a cohort (not about one class).
CREATE TABLE attendance_student_note (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL REFERENCES course_cohort(id),
    student_id UUID NOT NULL,
    observation VARCHAR(200) NOT NULL,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uq_attendance_student_note UNIQUE (course_cohort_id, student_id)
);
