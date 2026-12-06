-- HU-20, T-20.1: catálogo de insignias y otorgamientos. Baja lógica en las dos
-- tablas (RF-NFR-01): una insignia otorgada nunca se borra físicamente.
-- Las insignias del sistema (origin SYSTEM) son fijas y no pertenecen a ninguna
-- cohorte; las del profesor (TEACHER) siempre llevan su course_cohort_id.
-- criterion queda como texto: los tipos válidos y su validación son de T-20.3.
-- icon_code es la clave del ícono en el front, no la imagen: el dibujo lo
-- resuelve el front y puede cambiar sin migrar datos.
CREATE TABLE badge (
    id               UUID          PRIMARY KEY,
    course_cohort_id UUID,
    origin           VARCHAR(16)   NOT NULL,
    type             VARCHAR(16)   NOT NULL,
    name             VARCHAR(255)  NOT NULL,
    description      VARCHAR(1000),
    criterion        VARCHAR(40),
    criterion_value  INTEGER,
    node_id          UUID          REFERENCES node (id),
    icon_code        VARCHAR(64)   NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at       TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_badge_origin CHECK (origin IN ('SYSTEM', 'TEACHER')),
    CONSTRAINT ck_badge_type CHECK (type IN ('CROSS_CUTTING', 'PER_NODE')),
    CONSTRAINT ck_badge_origin_cohort CHECK (
        (origin = 'SYSTEM' AND course_cohort_id IS NULL)
        OR (origin = 'TEACHER' AND course_cohort_id IS NOT NULL)),
    CONSTRAINT ck_badge_per_node_node CHECK (type <> 'PER_NODE' OR node_id IS NOT NULL)
);
CREATE INDEX ix_badge_course_cohort ON badge (course_cohort_id);

-- Una insignia se otorga una sola vez por alumno y cohorte. El unique incluye
-- las filas dadas de baja: una baja lógica no habilita un segundo otorgamiento.
CREATE TABLE badge_award (
    id               UUID          PRIMARY KEY,
    course_cohort_id UUID          NOT NULL,
    student_id       UUID          NOT NULL,
    badge_id         UUID          NOT NULL REFERENCES badge (id),
    awarded_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at       TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_badge_award_student_badge UNIQUE (course_cohort_id, student_id, badge_id)
);
CREATE INDEX ix_badge_award_badge ON badge_award (badge_id);
