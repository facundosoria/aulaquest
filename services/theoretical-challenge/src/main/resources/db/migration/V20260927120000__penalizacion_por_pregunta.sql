-- =============================================================================
-- Penalizacion por pregunta
-- =============================================================================
-- Una pregunta puede restarle al alumno hasta lo que vale: su criterion trae
-- scoring.floor = -100 (V/F y opcion multiple). Los puntajes del contenido
-- siguen siendo positivos y sumando 100 (CI-69); lo negativo vive adentro de
-- la pregunta, no en su puntaje.
--
-- evaluation_item: lo obtenido va de -asignado a +asignado. El CHECK de V13
-- (0 <= obtenido <= asignado) rechazaba la penalizacion y rompia el cierre del
-- intento. La nota del intento se sigue recortando a 0..100 en GradingService.
-- =============================================================================

ALTER TABLE teoricos.evaluation_item
    DROP CONSTRAINT IF EXISTS ck_evaluation_item_points;
ALTER TABLE teoricos.evaluation_item
    ADD CONSTRAINT ck_evaluation_item_points
        CHECK (points_obtained BETWEEN -points_assigned AND points_assigned);
