-- Attendance module, phase 4: who exported the attendance history of a cohort and when.

CREATE TABLE attendance_export_audit (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL REFERENCES course_cohort(id),
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE INDEX idx_attendance_export_audit_cohort ON attendance_export_audit (course_cohort_id);
