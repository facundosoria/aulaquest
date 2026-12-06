-- HU-36, T-36.1: ancla cada unidad (section) a su sección de Courses.
-- Sin FK: la sección vive en otro servicio. NULL = unidad creada a mano en el editor.
ALTER TABLE section ADD COLUMN course_section_id UUID;

-- H2 (la base de los tests) no soporta índices parciales (WHERE en CREATE INDEX).
-- Se emula el índice parcial de PostgreSQL (db/migration-vendor/postgresql) con una
-- columna calculada que solo vale mientras la unidad está viva: así una sección de
-- Courses dada de baja y vuelta a publicar no choca con la baja anterior, y las
-- unidades manuales (course_section_id NULL) no colisionan entre sí.
ALTER TABLE section ADD COLUMN course_section_key UUID
    GENERATED ALWAYS AS (CASE WHEN deleted_at IS NULL THEN course_section_id ELSE NULL END);

CREATE UNIQUE INDEX uq_section_roadmap_course_section
    ON section (roadmap_id, course_section_key);
