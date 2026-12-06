-- Attendance module: a QR ticket can register only one student per class.

ALTER TABLE attendance_record
    ADD COLUMN ticket_nonce VARCHAR(64);

CREATE UNIQUE INDEX uq_attendance_record_ticket_nonce
    ON attendance_record (class_session_id, ticket_nonce);
