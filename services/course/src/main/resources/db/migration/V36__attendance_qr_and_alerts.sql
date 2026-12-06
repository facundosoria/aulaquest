-- Attendance module, phase 2: QR classes and network suspicion alerts.

ALTER TABLE class_session ADD COLUMN qr_secret BYTEA;
ALTER TABLE class_session ADD COLUMN teacher_ip VARCHAR(64);

CREATE TABLE attendance_alert (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    class_session_id UUID NOT NULL REFERENCES class_session(id),
    student_id UUID NOT NULL,
    related_student_id UUID,
    type VARCHAR(30) NOT NULL CHECK (type IN (
        'SHARED_DEVICE', 'OTHER_STUDENT_DEVICE', 'POSSIBLE_INCOGNITO',
        'NEW_DEVICE', 'NETWORK_CHANGED', 'EXTERNAL_NETWORK')),
    level VARCHAR(10) NOT NULL CHECK (level IN ('HIGH', 'MEDIUM', 'LOW')),
    -- Only the zone is kept: raw IP addresses never go into this table.
    network_zone VARCHAR(10) NOT NULL CHECK (network_zone IN ('CAMPUS', 'EXTERNAL', 'UNKNOWN')),
    resolved BOOLEAN NOT NULL DEFAULT FALSE,
    resolved_by UUID,
    resolved_at TIMESTAMP,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE INDEX idx_attendance_alert_class ON attendance_alert (class_session_id, resolved);
