-- HT-17, T-17.1 (DEC-017): un curso puede tener varios roadmaps y uno es el principal.
-- La variante H2 (db/migration-vendor/h2) llega al mismo esquema por otro camino.

-- Principal del curso: el que siguen resolviendo las rutas actuales por curso.
ALTER TABLE roadmap ADD COLUMN is_primary BOOLEAN NOT NULL DEFAULT FALSE;

-- Hasta V26 cada curso tiene a lo sumo un roadmap (UNIQUE), así que todos pasan a
-- ser principales, también los archivados o dados de baja: ningún curso queda sin
-- principal y el filtro de vigencia lo sigue haciendo el código.
UPDATE roadmap SET is_primary = TRUE;

-- El UNIQUE inline de V1 (curso_id UUID NOT NULL UNIQUE) conserva el nombre
-- automático de PostgreSQL aunque V2 y V12 renombraron la columna.
ALTER TABLE roadmap DROP CONSTRAINT roadmap_curso_id_key;

-- Un solo principal por curso. Parcial a propósito: los roadmaps no principales
-- del mismo curso no participan.
CREATE UNIQUE INDEX uq_roadmap_primary_course
    ON roadmap (course_cohort_id)
    WHERE is_primary;

-- Reemplaza al índice que respaldaba el UNIQUE: búsquedas de todos los roadmaps del curso.
CREATE INDEX idx_roadmap_course_cohort ON roadmap (course_cohort_id);
