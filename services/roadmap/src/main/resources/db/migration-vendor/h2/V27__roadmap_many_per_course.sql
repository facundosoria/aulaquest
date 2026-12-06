-- HT-17, T-17.1 (DEC-017): un curso puede tener varios roadmaps y uno es el principal.
-- Variante H2 (la base de los tests) de db/migration-vendor/postgresql: mismo esquema final.

-- Principal del curso: el que siguen resolviendo las rutas actuales por curso.
ALTER TABLE roadmap ADD COLUMN is_primary BOOLEAN NOT NULL DEFAULT FALSE;

-- Hasta V26 cada curso tiene a lo sumo un roadmap (UNIQUE), así que todos pasan a
-- ser principales, también los archivados o dados de baja: ningún curso queda sin
-- principal y el filtro de vigencia lo sigue haciendo el código.
UPDATE roadmap SET is_primary = TRUE;

-- H2 le puso al UNIQUE inline de V1 un nombre automático (CONSTRAINT_nn) que depende
-- del orden de creación de los objetos, así que no se puede borrar por nombre. Se
-- recrea la columna: al borrar la original, H2 borra con ella su UNIQUE.
ALTER TABLE roadmap ADD COLUMN course_cohort_id_v27 UUID;
UPDATE roadmap SET course_cohort_id_v27 = course_cohort_id;
ALTER TABLE roadmap DROP COLUMN course_cohort_id;
ALTER TABLE roadmap ALTER COLUMN course_cohort_id_v27 RENAME TO course_cohort_id;
ALTER TABLE roadmap ALTER COLUMN course_cohort_id SET NOT NULL;

-- H2 no soporta índices parciales (WHERE en CREATE INDEX). Se emula el de PostgreSQL
-- con una columna calculada que solo vale en el principal: los no principales quedan
-- en NULL y no colisionan entre sí.
ALTER TABLE roadmap ADD COLUMN primary_course_cohort_id UUID
    GENERATED ALWAYS AS (CASE WHEN is_primary THEN course_cohort_id ELSE NULL END);

CREATE UNIQUE INDEX uq_roadmap_primary_course ON roadmap (primary_course_cohort_id);

-- Búsquedas de todos los roadmaps del curso.
CREATE INDEX idx_roadmap_course_cohort ON roadmap (course_cohort_id);
