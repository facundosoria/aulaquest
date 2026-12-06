-- Avatar 3D global del alumno: uno por alumno, no por curso.
-- El avatar viaja con el alumno entre cursos y dispositivos. `avatar` guarda
-- la estructura opaca del front (ids del catalogo); Roadmap no la valida.
-- SQL estandar: aplica igual en PostgreSQL (produccion) y en H2 modo PostgreSQL.
CREATE TABLE student_global_avatar (
    id         UUID          PRIMARY KEY,
    student_id UUID          NOT NULL,
    avatar     VARCHAR(2000) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_student_global_avatar_student UNIQUE (student_id)
);
