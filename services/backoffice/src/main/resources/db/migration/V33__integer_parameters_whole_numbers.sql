-- V33__integer_parameters_whole_numbers.sql
-- Los parametros enteros quedan guardados (y se sirven por el GET y por el evento) como enteros JSON.
-- Tarea: issue #172 (Accounting, Tema 08). Un valor como 3.0 o "3" lo rechazan los consumidores
-- (Accounting acepta solo Byte, Short, Integer o Long), asi que se reescribe como 3.
--
-- Alcanza PAR-12 (initial_lives, max_lives), las monedas y precios de PAR-03 y PAR-07 (cada campo
-- del objeto, los lee T09) y los escalares INTEGER que valida ScalarRules.
-- Solo toca una fila cuyo numero se escribe distinto (3.0 -> 3, "3" -> 3); si ya es entero no
-- hace nada, asi que correrla otra vez es inocua. Como en V31 y V32, deja una version nueva con
-- su fila de historial: los consumidores congelan la version, asi que el valor nuevo no puede
-- reutilizar el numero anterior.
--
-- No hace exactamente lo mismo que ValueRulesSupport.wholeNumbersAsLong (el normalize de la API):
--   * whole_fields mira un solo nivel del objeto; Java recorre mapas y listas a cualquier profundidad.
--     Las seeds de PAR-03 y PAR-07 son planas, asi que hoy no cambia nada.
--   * El tope aca es 2^53 - 1 (el entero exacto mas grande de un double JSON); en Java es Long.MAX_VALUE.
--   * Aca el texto numerico ("3", " -3 ") se convierte, porque es basura vieja que se limpia una sola
--     vez; la API lo deja como texto para que validate() lo rechace con 400.
-- La lista de escalares de abajo es la misma que ParameterValueRules.INTEGER_KEYS.

-- Devuelve el entero de un numero sin parte decimal o de un texto numerico con ceros decimales;
-- cualquier otro valor (3.5, "abc", null, un numero demasiado grande) vuelve igual.
CREATE OR REPLACE FUNCTION pg_temp.whole_int(v jsonb) RETURNS jsonb AS $$
    SELECT CASE
        WHEN jsonb_typeof(v) = 'number'
             AND abs((v #>> '{}')::numeric) <= 9007199254740991
             AND (v #>> '{}')::numeric = trunc((v #>> '{}')::numeric)
            THEN to_jsonb(trunc((v #>> '{}')::numeric)::bigint)
        WHEN jsonb_typeof(v) = 'string'
             AND (v #>> '{}') ~ '^\s*-?[0-9]{1,15}(\.0+)?\s*$'
            THEN to_jsonb(trunc(btrim(v #>> '{}')::numeric)::bigint)
        ELSE v
    END
$$ LANGUAGE sql IMMUTABLE;

-- Aplica whole_int a cada campo de un objeto (PAR-03, PAR-07); si el valor no es objeto
-- lo devuelve sin tocar para evitar errores en jsonb_each.
CREATE OR REPLACE FUNCTION pg_temp.whole_fields(o jsonb) RETURNS jsonb AS $$
    SELECT CASE
        WHEN jsonb_typeof(o) = 'object'
            THEN COALESCE(jsonb_object_agg(e.key, pg_temp.whole_int(e.value)), '{}'::jsonb)
        ELSE o
    END
    FROM jsonb_each(
        CASE WHEN jsonb_typeof(o) = 'object' THEN o ELSE '{}'::jsonb END
    ) AS e
$$ LANGUAGE sql IMMUTABLE;

-- Se compara el texto y no el jsonb: para jsonb, 3 y 3.0 son iguales.
WITH normalized AS (
    UPDATE administration.global_parameter
    SET value = CASE
                    WHEN param_key = 'PAR-12' THEN (value - 'initial_lives' - 'max_lives')
                        || jsonb_build_object('initial_lives', pg_temp.whole_int(value -> 'initial_lives'),
                                              'max_lives', pg_temp.whole_int(value -> 'max_lives'))
                    WHEN param_key IN ('PAR-03', 'PAR-07') THEN pg_temp.whole_fields(value)
                    ELSE pg_temp.whole_int(value)
                END,
        version = version + 1,
        updated_by = 'SYSTEM_ALIGN',
        updated_at = CURRENT_TIMESTAMP
    WHERE (param_key = 'PAR-12'
           AND jsonb_typeof(value) = 'object'
           AND value ? 'initial_lives'
           AND value ? 'max_lives'
           AND (pg_temp.whole_int(value -> 'initial_lives')::text IS DISTINCT FROM (value -> 'initial_lives')::text
                OR pg_temp.whole_int(value -> 'max_lives')::text IS DISTINCT FROM (value -> 'max_lives')::text))
       OR (param_key IN ('PAR-03', 'PAR-07')
           AND jsonb_typeof(value) = 'object'
           AND pg_temp.whole_fields(value)::text <> value::text)
       OR (param_key IN ('PAR-04', 'PAR-05', 'PAR-06', 'PAR-08', 'PAR-10', 'PAR-11', 'PAR-13', 'PAR-16',
                         'PAR-17', 'PAR-18', 'PAR-19', 'PAR-20', 'PAR-22', 'PAR-23', 'PAR-24')
           AND pg_temp.whole_int(value)::text <> value::text)
    RETURNING param_key, value, version, updated_by, updated_at
)
INSERT INTO administration.global_parameter_history (param_key, value, version, reason, updated_by, updated_at)
SELECT param_key, value, version, 'Whole numbers stored as integers (issue #172)', updated_by, updated_at
FROM normalized;

-- Las funciones de pg_temp viven toda la sesion, y Flyway corre las migraciones pendientes en la
-- misma conexion: se borran para que una migracion posterior pueda usar los mismos nombres.
DROP FUNCTION IF EXISTS pg_temp.whole_fields(jsonb);
DROP FUNCTION IF EXISTS pg_temp.whole_int(jsonb);
