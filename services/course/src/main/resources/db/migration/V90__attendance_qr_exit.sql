-- Attendance module: exit QR classes. A logged-in student shows a personal exit pass; the
-- professor, or a phone the professor enabled, scans it and only then sets PRESENT.

ALTER TABLE class_session DROP CONSTRAINT class_session_method_check;
ALTER TABLE class_session
    ADD CONSTRAINT class_session_method_check CHECK (method IN ('MANUAL', 'QR', 'QR_EXIT'));

ALTER TABLE attendance_record DROP CONSTRAINT attendance_record_method_check;
ALTER TABLE attendance_record
    ADD CONSTRAINT attendance_record_method_check CHECK (method IN ('MANUAL', 'QR', 'QR_EXIT'));

-- Phones the professor enabled to scan the passes of one exit class. The professor shows a
-- single-use pairing code on their own screen; the phone that scans it receives a credential.
-- Only SHA-256 hashes of the code and of the credential are stored.
CREATE TABLE attendance_exit_scanner (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    class_session_id UUID NOT NULL REFERENCES class_session(id),
    number INTEGER NOT NULL,
    pairing_code_hash VARCHAR(64) NOT NULL,
    pairing_expires_at TIMESTAMP NOT NULL,
    credential_hash VARCHAR(64),
    paired_at TIMESTAMP,
    last_used_at TIMESTAMP,
    revoked_at TIMESTAMP,
    revoked_by UUID,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uq_attendance_exit_scanner_class_number UNIQUE (class_session_id, number),
    CONSTRAINT uq_attendance_exit_scanner_pairing UNIQUE (pairing_code_hash),
    CONSTRAINT uq_attendance_exit_scanner_credential UNIQUE (credential_hash)
);

-- Exit pass of one student in one exit class.
CREATE TABLE attendance_exit_pass (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    class_session_id UUID NOT NULL REFERENCES class_session(id),
    student_id UUID NOT NULL,
    -- Random value carried by the QR on the phone of the student; it identifies the pass.
    token VARCHAR(64) NOT NULL,
    redeemed_at TIMESTAMP,
    redeemed_by UUID,
    redeemed_scanner_id UUID REFERENCES attendance_exit_scanner(id),
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uq_attendance_exit_pass_class_student UNIQUE (class_session_id, student_id),
    CONSTRAINT uq_attendance_exit_pass_token UNIQUE (token)
);
