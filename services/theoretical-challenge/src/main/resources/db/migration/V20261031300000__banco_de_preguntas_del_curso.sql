-- V20261031300000: el banco de preguntas es del curso, no del autor.
--
-- Con HU111 cada pregunta esta en un curso, pero el banco seguia siendo de quien la escribio. Ahora cualquier
-- docente del curso la ve y la usa, y la copia del catalogo (HU89) se hace una vez por curso: si otro docente ya
-- la copio ahi, el segundo recibe esa misma copia. El indice lleva la organizacion, como la busqueda de la copia
-- anterior: asi el reintento que pierde la carrera siempre encuentra la copia ganadora (HU112).
--
-- Las preguntas sin curso (anteriores a HU111) siguen siendo de su autor y no entran en este indice: su columna
-- es NULL y PostgreSQL no compara NULL contra NULL.

DROP INDEX IF EXISTS teoricos.ux_items_author_course_marketplace_source;

CREATE UNIQUE INDEX IF NOT EXISTS ux_items_course_marketplace_source
    ON teoricos.items (organization_id, course_cohort_id, marketplace_source_version_id)
    WHERE deleted_at IS NULL AND marketplace_source_version_id IS NOT NULL;

-- El banco del curso filtra por organizacion y curso sobre las preguntas vivas, sin pasar por el autor.
CREATE INDEX IF NOT EXISTS idx_items_active_by_course
    ON teoricos.items (organization_id, course_cohort_id)
    WHERE deleted_at IS NULL;
