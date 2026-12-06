-- V20261104120000: BAN-07 - categorias del banco del curso.
--
-- Una categoria con course_cohort_id es del curso: la ven y la usan todos sus docentes, como el banco
-- (HU111). Las que ya existen quedan sin curso: siguen siendo personales de su autor, para no mezclar
-- categorias de dos profesores con el mismo nombre en un curso.
--
-- El nombre no se repite entre las vivas del mismo curso, ni entre las personales vivas del mismo
-- profesor, sin distinguir mayusculas. El indice personal anterior se reemplaza para que no choque una
-- categoria del curso con una personal del mismo profesor.

ALTER TABLE teoricos.item_categories ADD COLUMN course_cohort_id UUID;

DROP INDEX IF EXISTS teoricos.ux_item_categories_author_name;

CREATE UNIQUE INDEX IF NOT EXISTS ux_item_categories_author_name
    ON teoricos.item_categories (author_id, lower(name))
    WHERE deleted_at IS NULL AND course_cohort_id IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS ux_item_categories_course_name
    ON teoricos.item_categories (organization_id, course_cohort_id, lower(name))
    WHERE deleted_at IS NULL AND course_cohort_id IS NOT NULL;
