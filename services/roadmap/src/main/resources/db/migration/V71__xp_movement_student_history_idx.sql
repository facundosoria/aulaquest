-- Historial de XP por alumno y cohorte (#349): filtra por student_id + course_cohort_id
-- y ordena por recorded_at DESC, id DESC.
CREATE INDEX idx_xp_movement_student_history ON xp_movement (student_id, course_cohort_id, recorded_at DESC, id DESC);
