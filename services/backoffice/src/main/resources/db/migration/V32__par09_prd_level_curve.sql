-- V32__par09_prd_level_curve.sql
-- PAR-09 pasa a la curva de los 10 niveles predefinidos del PRD (Tabla 4, §4.1).
-- La V2 sembró 5 niveles con otros XP, por debajo del mínimo de 10 que ahora exige el backend.
--
-- Solo reemplaza una curva con menos de 10 niveles (la sembrada en V2, o una que un admin
-- dejó corta). Una curva de 10 o más niveles la respeta. Como en V31, deja una versión nueva
-- con su fila de historial: los consumidores congelan la versión, así que el valor nuevo no
-- puede reutilizar el número anterior.

WITH aligned AS (
    UPDATE administration.global_parameter
    SET value = '{"level_1": 0, "level_2": 250, "level_3": 600, "level_4": 1100, "level_5": 1800,
                  "level_6": 2800, "level_7": 4200, "level_8": 6000, "level_9": 8500, "level_10": 12000}'::jsonb,
        version = version + 1,
        updated_by = 'SYSTEM_ALIGN',
        updated_at = CURRENT_TIMESTAMP
    WHERE param_key = 'PAR-09'
      AND (CASE jsonb_typeof(value)
               WHEN 'object' THEN (SELECT COUNT(*) FROM jsonb_object_keys(value))
               WHEN 'array'  THEN jsonb_array_length(value)
               ELSE 0
           END) < 10
    RETURNING param_key, value, version, updated_by, updated_at
)
INSERT INTO administration.global_parameter_history (param_key, value, version, reason, updated_by, updated_at)
SELECT param_key, value, version, 'PAR-09 curva de 10 niveles del PRD (minimo de 10 niveles)', updated_by, updated_at
FROM aligned;
