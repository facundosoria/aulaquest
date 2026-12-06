-- HU-69, T-69.2: personaje guía del curso (por defecto «Hernán»). Uno por curso-cohorte.
-- `name` es el nombre que elige el profesor (ej. «Marta») y vale en todos los biomas.
-- `look` es el aspecto elegido (pelo, barba y sus colores), estructura opaca del front
-- como student_avatar: Roadmap no la valida ni la interpreta. Vale en todos los biomas;
-- cada bioma le suma su accesorio en el front. Null = el valor por defecto del front.
-- Baja lógica como el resto (RF-NFR-01): la restricción única incluye las filas
-- dadas de baja, así que guardar de nuevo restaura la fila en vez de insertar.
CREATE TABLE course_mentor (
    id               UUID          PRIMARY KEY,
    course_cohort_id UUID          NOT NULL,
    name             VARCHAR(40),
    look             VARCHAR(2000),
    updated_by       UUID,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at       TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_course_mentor_course UNIQUE (course_cohort_id)
);
