-- Índice compuesto para el listado ordenado y el reordenamiento de secciones
-- por cohorte. Soporta el objetivo de rendimiento (listado paginado de una
-- cohorte con muchas secciones) evitando escaneos completos de la tabla.
CREATE INDEX IF NOT EXISTS idx_course_section_cohort_order
    ON course_section (course_cohort_id, order_index);
