-- V20261104143000: BAN-07 - subcategorias del banco del curso.
--
-- Una subcategoria es una categoria del curso con parent_id: su categoria padre, del mismo curso. Hay un
-- solo nivel (una subcategoria no tiene hijas), lo valida el servicio. El padre no cambia despues del alta.
--
-- El nombre de una categoria de primer nivel no se repite en el curso; el de una subcategoria, solo entre
-- sus hermanas: puede haber "Teoria" dentro de "Java" y dentro de "SQL".

ALTER TABLE teoricos.item_categories ADD COLUMN parent_id BIGINT REFERENCES teoricos.item_categories (id);

ALTER TABLE teoricos.item_categories ADD CONSTRAINT ck_item_categories_parent_of_course
    CHECK (parent_id IS NULL OR (course_cohort_id IS NOT NULL AND parent_id <> id));

DROP INDEX IF EXISTS teoricos.ux_item_categories_course_name;

CREATE UNIQUE INDEX IF NOT EXISTS ux_item_categories_course_name
    ON teoricos.item_categories (organization_id, course_cohort_id, lower(name))
    WHERE deleted_at IS NULL AND course_cohort_id IS NOT NULL AND parent_id IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS ux_item_categories_parent_name
    ON teoricos.item_categories (parent_id, lower(name))
    WHERE deleted_at IS NULL AND parent_id IS NOT NULL;
