-- Insignias por curso: las 7 insignias del sistema que llevan un número pasan a ser criterios que el
-- profesor configura para su curso (MIN_XP, LEVEL_REACHED, MAX_STREAK), así que dejan de venir hechas.
-- Hito de XP Bronce/Plata/Oro (V17), Subiste de nivel (V17) y Constancia 30/60/90 días (V61).
--
-- Baja lógica, no DELETE: badge_award las referencia y los alumnos que ya las ganaron las siguen viendo
-- en «Mis insignias» (StudentBadgeService lee también las dadas de baja, DEC-005). BadgeEvaluator solo
-- ve las visibles, así que dejan de otorgarse. El IS NULL la hace idempotente.
UPDATE badge
   SET deleted_at = CURRENT_TIMESTAMP
 WHERE deleted_at IS NULL
   AND id IN (
       'b0d6e000-0000-4000-8000-000000000001',
       'b0d6e000-0000-4000-8000-000000000002',
       'b0d6e000-0000-4000-8000-000000000003',
       'b0d6e000-0000-4000-8000-000000000004',
       'b0d6e000-0000-4000-8000-000000000013',
       'b0d6e000-0000-4000-8000-000000000014',
       'b0d6e000-0000-4000-8000-000000000015');
