-- V20261020174344: HU111 - el curso (cohorte de Cursos, Tema 02) de cada pregunta del banco.
--
-- Una pregunta esta en un unico curso, asi que alcanza con una columna y no hace falta una tabla
-- de asociacion como la de categorias (HU110). La cohorte es de otro grupo: se guarda su id y no
-- hay FK, igual que origin_course_cohort_id (HU91).
--
-- Queda nullable solo por las preguntas que ya existen, que todavia no tienen curso. Las nuevas lo
-- traen siempre: el back no deja crear una pregunta del banco fuera de un curso. Las copias que se
-- hacen al componer (HU50) no son del banco y tampoco llevan curso.

ALTER TABLE teoricos.items ADD COLUMN IF NOT EXISTS course_cohort_id UUID;

-- El banco del curso filtra por autor y curso sobre las preguntas vivas, como el listado de hoy
-- filtra por autor (V4).
CREATE INDEX IF NOT EXISTS idx_items_active_by_author_course
    ON teoricos.items (author_id, course_cohort_id)
    WHERE deleted_at IS NULL;

-- La copia del catalogo (HU89) se repite por curso, no por profesor: copiar la misma version
-- en otro curso es otra pregunta del banco de ese curso. El doble clic en el mismo curso sigue
-- chocando con el indice y el servicio devuelve la copia que ya estaba. Las copias anteriores a
-- HU111 no tienen curso y no se pueden repetir: ninguna copia nueva nace sin curso.
DROP INDEX IF EXISTS teoricos.ux_items_author_marketplace_source;

CREATE UNIQUE INDEX IF NOT EXISTS ux_items_author_course_marketplace_source
    ON teoricos.items (author_id, course_cohort_id, marketplace_source_version_id)
    WHERE deleted_at IS NULL AND marketplace_source_version_id IS NOT NULL;
