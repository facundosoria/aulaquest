-- The color of a status is not configurable: present is green, absent is red and the tags are gray.
UPDATE attendance_status SET color = 'GREEN' WHERE system_defined = TRUE AND code = 'PRESENT';
UPDATE attendance_status SET color = 'RED' WHERE system_defined = TRUE AND code = 'ABSENT';
UPDATE attendance_status SET color = 'GRAY' WHERE system_defined = FALSE;
