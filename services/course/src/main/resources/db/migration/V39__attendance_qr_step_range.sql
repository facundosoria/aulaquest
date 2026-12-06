-- The QR step is 3 to 5 seconds everywhere: V38 allowed up to 30, which the service never accepted.

UPDATE attendance_settings SET qr_step_seconds = 5 WHERE qr_step_seconds > 5;

ALTER TABLE attendance_settings DROP CONSTRAINT attendance_settings_qr_step_seconds_check;

ALTER TABLE attendance_settings
    ADD CONSTRAINT attendance_settings_qr_step_seconds_check CHECK (qr_step_seconds BETWEEN 3 AND 5);
