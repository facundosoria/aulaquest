-- Attendance module, phase 1: per-cohort statuses and settings, classes and records.

CREATE TABLE attendance_status (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL REFERENCES course_cohort(id),
    code VARCHAR(40) NOT NULL,
    name VARCHAR(24) NOT NULL,
    letter VARCHAR(1) NOT NULL,
    color VARCHAR(10) NOT NULL
        CHECK (color IN ('GREEN', 'RED', 'AMBER', 'ORANGE', 'BLUE', 'VIOLET', 'GRAY')),
    status_value NUMERIC(3, 2) NOT NULL CHECK (status_value >= 0 AND status_value <= 1),
    system_defined BOOLEAN NOT NULL DEFAULT FALSE,
    sort_order INT NOT NULL DEFAULT 0,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    -- For statuses this flag is the "active" attribute: an inactive status is
    -- not offered for new marks but stays visible in history.
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uq_attendance_status_code UNIQUE (course_cohort_id, code)
);
CREATE UNIQUE INDEX uq_attendance_status_active_letter
    ON attendance_status (course_cohort_id, letter)
    WHERE is_active = TRUE;

CREATE TABLE attendance_settings (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL UNIQUE REFERENCES course_cohort(id),
    entry_mode VARCHAR(10) NOT NULL DEFAULT 'KEYS' CHECK (entry_mode IN ('KEYS', 'CHECKS')),
    next_student_key VARCHAR(20) NOT NULL DEFAULT 'ArrowDown',
    alert_high_visible BOOLEAN NOT NULL DEFAULT TRUE,
    alert_medium_visible BOOLEAN NOT NULL DEFAULT TRUE,
    alert_low_visible BOOLEAN NOT NULL DEFAULT TRUE,
    absence_threshold_type VARCHAR(10) NOT NULL DEFAULT 'COUNT'
        CHECK (absence_threshold_type IN ('COUNT', 'PERCENT')),
    absence_threshold_count INT NOT NULL DEFAULT 3
        CHECK (absence_threshold_count BETWEEN 1 AND 30),
    absence_threshold_percent INT NOT NULL DEFAULT 25
        CHECK (absence_threshold_percent BETWEEN 1 AND 100),
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE class_session (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL REFERENCES course_cohort(id),
    class_date DATE NOT NULL,
    label VARCHAR(40),
    method VARCHAR(10) NOT NULL CHECK (method IN ('MANUAL', 'QR')),
    status VARCHAR(10) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'CLOSED')),
    opened_by UUID NOT NULL,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE INDEX idx_class_session_cohort_date ON class_session (course_cohort_id, class_date);

CREATE TABLE attendance_record (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    class_session_id UUID NOT NULL REFERENCES class_session(id),
    student_id UUID NOT NULL,
    status_id UUID NOT NULL REFERENCES attendance_status(id),
    method VARCHAR(10) NOT NULL CHECK (method IN ('MANUAL', 'QR')),
    marked_by VARCHAR(10) NOT NULL CHECK (marked_by IN ('STUDENT', 'PROFESSOR')),
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uq_attendance_record_class_student UNIQUE (class_session_id, student_id)
);
CREATE INDEX idx_attendance_record_status ON attendance_record (status_id);
