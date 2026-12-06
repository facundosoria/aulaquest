-- Open attempt count per course (issue #125): lets Cursos ask how many attempts
-- of a course are still open without scanning the whole attempt table.
CREATE INDEX idx_attempt_course_status ON attempt (course_id, status);
