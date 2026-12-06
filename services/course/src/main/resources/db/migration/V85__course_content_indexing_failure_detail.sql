-- Detalle del fallo de indexación: un sub-código estable y una pista en lenguaje
-- natural para que el docente pueda corregir el material sin adivinar.
ALTER TABLE course_content
    ADD COLUMN indexing_failure_sub_reason VARCHAR(64),
    ADD COLUMN indexing_failure_hint VARCHAR(500);
