-- T-01.2: el curso es la cohorte de Courses (courseCohortId) y RF-NFR-01
-- no admite excepciones: completed_node y xp_movement tambien llevan
-- deleted_at. Solo agrega/renombra; no toca datos ni restricciones anteriores.
-- Las rutas REST conservan /courses/{courseId}: el mapeo vive en ESTRUCTURA.md.

ALTER TABLE roadmap RENAME COLUMN course_id TO course_cohort_id;
ALTER TABLE student_course RENAME COLUMN course_id TO course_cohort_id;
ALTER TABLE xp_movement RENAME COLUMN course_id TO course_cohort_id;

ALTER TABLE completed_node ADD COLUMN deleted_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE xp_movement ADD COLUMN deleted_at TIMESTAMP WITH TIME ZONE;
