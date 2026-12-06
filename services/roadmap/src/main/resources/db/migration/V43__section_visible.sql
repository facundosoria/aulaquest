-- Visibilidad de la unidad para el alumno (espejo de is_visible de Courses, T-36.3): ocultar una unidad
-- no es darla de baja. La unidad oculta conserva sus nodos, el docente la sigue viendo marcada y el
-- alumno no la recibe. Las secciones existentes y las unidades manuales quedan visibles.
ALTER TABLE section ADD COLUMN visible BOOLEAN NOT NULL DEFAULT TRUE;
