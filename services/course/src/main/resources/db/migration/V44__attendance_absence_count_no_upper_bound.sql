-- The absence count that flags a student has no upper bound: it only has to be greater than 0.
ALTER TABLE attendance_settings DROP CONSTRAINT IF EXISTS attendance_settings_absence_threshold_count_check;
ALTER TABLE attendance_settings ADD CONSTRAINT attendance_settings_absence_threshold_count_check CHECK (absence_threshold_count >= 1);
