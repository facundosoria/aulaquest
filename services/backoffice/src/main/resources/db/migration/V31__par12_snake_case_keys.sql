-- V31__par12_snake_case_keys.sql
-- PAR-12 pasa sus claves a snake_case: initialLives/maxLives -> initial_lives/max_lives.
-- Tarea: issue #164 (Accounting, Tema 08) · equipo.
-- Referencia: contratos-kafka v8 (wire snake_case) · backoffice-t08-banco-contract.
--
-- Conserva los números vigentes (un admin pudo haberlos cambiado desde el panel)
-- y deja una versión nueva con su fila de historial, como la V24 con PAR-14:
-- los consumidores congelan la versión, así que el valor nuevo no puede
-- reutilizar el número de versión anterior. Si PAR-12 ya no tiene las claves
-- camelCase, no toca nada.

WITH renamed AS (
    UPDATE administration.global_parameter
    SET value = (value - 'initialLives' - 'maxLives')
                || jsonb_build_object('initial_lives', value -> 'initialLives',
                                      'max_lives', value -> 'maxLives'),
        version = version + 1,
        updated_by = 'SYSTEM_ALIGN',
        updated_at = CURRENT_TIMESTAMP
    WHERE param_key = 'PAR-12'
      AND value ? 'initialLives'
      AND value ? 'maxLives'
    RETURNING param_key, value, version, updated_by, updated_at
)
INSERT INTO administration.global_parameter_history (param_key, value, version, reason, updated_by, updated_at)
SELECT param_key, value, version, 'PAR-12 snake_case keys (contratos-kafka v8, issue #164)', updated_by, updated_at
FROM renamed;
