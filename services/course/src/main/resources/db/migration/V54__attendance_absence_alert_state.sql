-- Whether a student is already on absence alert in a cohort, so the alert is sent only when the student enters it.
CREATE TABLE attendance_absence_alert_state (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL REFERENCES course_cohort(id),
    student_id UUID NOT NULL,
    flagged BOOLEAN NOT NULL,
    notified_at TIMESTAMP,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uq_attendance_absence_alert_state UNIQUE (course_cohort_id, student_id)
);
