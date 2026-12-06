-- HU-36, T-36.1: ancla cada unidad (section) a su sección de Courses.
-- Sin FK: la sección vive en otro servicio. NULL = unidad creada a mano en el editor.
ALTER TABLE section ADD COLUMN course_section_id UUID;

-- Una unidad activa por sección de Courses. El índice es parcial a propósito:
-- al inactivarse una sección en Courses la unidad se da de baja lógica y, si
-- Courses la vuelve a publicar, se crea una unidad nueva sin chocar con la baja
-- anterior. Las unidades manuales (course_section_id NULL) no participan.
CREATE UNIQUE INDEX uq_section_roadmap_course_section
    ON section (roadmap_id, course_section_id)
    WHERE deleted_at IS NULL AND course_section_id IS NOT NULL;
