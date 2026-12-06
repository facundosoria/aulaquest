-- HU-73, T-73.1: días con actividad por alumno y cohorte (base de la racha).
-- Un día cuenta si el alumno completó un nodo o leyó un contenido obligatorio.
-- Append-only (DEC-005): nunca se borra ni se edita, solo se inserta.
-- La unicidad por (estudiante, cohorte, día) hace idempotente el registro:
-- dos actividades el mismo día dejan una sola fila.
CREATE TABLE daily_activity (
    id               UUID          PRIMARY KEY,
    student_id       UUID          NOT NULL,
    course_cohort_id UUID          NOT NULL,
    activity_day     DATE          NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_daily_activity_student_day UNIQUE (student_id, course_cohort_id, activity_day)
);
CREATE INDEX ix_daily_activity_student_cohort ON daily_activity (student_id, course_cohort_id);
