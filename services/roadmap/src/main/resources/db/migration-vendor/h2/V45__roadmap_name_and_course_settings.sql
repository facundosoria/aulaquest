-- HU-57, T-57.1 y T-57.2 (DEC-017): el profesor habilita varios roadmaps en un
-- curso y los crea, renombra y archiva.
-- Variante H2 (la base de los tests) de db/migration-vendor/postgresql: mismo esquema final.

-- Ajustes propios de Roadmap sobre un curso de Courses (no hay tabla de cursos
-- acá, igual que student_course). Sin fila = valores por defecto: un solo roadmap.
CREATE TABLE course_settings (
    course_cohort_id          UUID    PRIMARY KEY,
    multiple_roadmaps_allowed BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at                TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at                TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at                TIMESTAMP WITH TIME ZONE
);

-- Nombre visible del roadmap, obligatorio.
ALTER TABLE roadmap ADD COLUMN name VARCHAR(120);

-- Backfill: el principal de cada curso se llama "Roadmap principal". Si un curso
-- ya tuviera más de uno (T-17.1 lo admite), los demás se numeran para no chocar.
UPDATE roadmap
SET name = (SELECT CASE WHEN n.position = 1 THEN 'Roadmap principal' ELSE 'Roadmap ' || n.position END
            FROM (SELECT r.id, ROW_NUMBER() OVER (PARTITION BY r.course_cohort_id
                                                  ORDER BY r.is_primary DESC, r.created_at, r.id) AS position
                  FROM roadmap r) n
            WHERE n.id = roadmap.id);

ALTER TABLE roadmap ALTER COLUMN name SET NOT NULL;

-- H2 no soporta índices parciales (WHERE en CREATE INDEX). Se emula el de PostgreSQL
-- con una columna calculada que solo vale mientras el roadmap está vigente: los
-- archivados (baja lógica) quedan en NULL y su nombre se puede reusar.
ALTER TABLE roadmap ADD COLUMN live_name_key VARCHAR(120)
    GENERATED ALWAYS AS (CASE WHEN deleted_at IS NULL THEN LOWER(name) ELSE NULL END);

CREATE UNIQUE INDEX uq_roadmap_course_name ON roadmap (course_cohort_id, live_name_key);
