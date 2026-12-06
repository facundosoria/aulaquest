-- T4 (#203): avatar 3D del alumno por curso.
-- Uno por (alumno, curso): el front lo edita en cualquier vista y se comparte
-- entre grupo y unidad. `avatar` guarda la estructura opaca del front (los ids
-- del catalogo); Roadmap no la valida ni la interpreta. SQL estandar: aplica
-- igual en PostgreSQL (produccion) y en H2 modo PostgreSQL (tests).
-- Baja logica como el resto (RF-NFR-01): la restriccion unica incluye las filas
-- dadas de baja, asi que guardar de nuevo restaura la fila en vez de insertar.
CREATE TABLE student_avatar (
    id               UUID          PRIMARY KEY,
    course_cohort_id UUID          NOT NULL,
    student_id       UUID          NOT NULL,
    avatar           VARCHAR(2000) NOT NULL,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at       TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_student_avatar_course_student UNIQUE (course_cohort_id, student_id)
);
