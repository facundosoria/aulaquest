-- Attendance is present or absent. Other statuses become tags that complement the mark, and a record can carry a note.

ALTER TABLE attendance_record ADD COLUMN observation VARCHAR(500);

CREATE TABLE attendance_record_tag (
    record_id UUID NOT NULL REFERENCES attendance_record(id) ON DELETE CASCADE,
    status_id UUID NOT NULL REFERENCES attendance_status(id),
    PRIMARY KEY (record_id, status_id)
);
CREATE INDEX idx_attendance_record_tag_status ON attendance_record_tag (status_id);

-- A record marked with a custom status keeps it as a tag, over present (it counted) or absent (it did not).
INSERT INTO attendance_record_tag (record_id, status_id)
SELECT r.id, r.status_id
FROM attendance_record r
JOIN attendance_status s ON s.id = r.status_id
WHERE s.system_defined = FALSE;

UPDATE attendance_record r
SET status_id = (
    SELECT base.id
    FROM attendance_status s
    JOIN attendance_status base
      ON base.course_cohort_id = s.course_cohort_id
     AND base.system_defined = TRUE
     AND base.code = CASE WHEN s.status_value > 0 THEN 'PRESENT' ELSE 'ABSENT' END
    WHERE s.id = r.status_id)
WHERE r.status_id IN (SELECT id FROM attendance_status WHERE system_defined = FALSE);

-- The value of a status is no longer configurable: present counts 1, absent 0, tags do not count.
UPDATE attendance_status SET status_value = 1.00 WHERE system_defined = FALSE;

-- The checkbox list is the default way to take attendance.
ALTER TABLE attendance_settings ALTER COLUMN entry_mode SET DEFAULT 'CHECKS';
UPDATE attendance_settings SET entry_mode = 'CHECKS';
