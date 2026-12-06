-- New cohorts start with 10 absences or 50 percent. Settings that already exist keep their values.
ALTER TABLE attendance_settings ALTER COLUMN absence_threshold_count SET DEFAULT 10;
ALTER TABLE attendance_settings ALTER COLUMN absence_threshold_percent SET DEFAULT 50;
