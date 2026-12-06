-- HU91 - Respaldo lexico cuando falla la IA.
--
-- Cuando el Tema 07 responde ai_outcome UNAVAILABLE, la respuesta trae igual el resultado del camino sin
-- IA (correct, review_reason, terminos). Se guarda como respaldo mientras la IA se sigue reintentando, con
-- el estado todavia REQUESTED, y recien al vencer give-up-after pasa a ser la sugerencia (SUGGESTED).
--
-- El CHECK de V20261017201459 exigia los datos de la sugerencia solo con SUGGESTED. Se reemplaza por uno
-- que sigue igual de estricto con SUGGESTED y con los demas estados, y que en REQUESTED admite el respaldo
-- completo o nada, pero nunca suggestion_source ni suggested_at: un respaldo no es una sugerencia hasta
-- que se promueve. La migracion vieja no se edita (Flyway valida su checksum).

ALTER TABLE teoricos.manual_correction DROP CONSTRAINT IF EXISTS ck_manual_correction_suggestion;

ALTER TABLE teoricos.manual_correction ADD CONSTRAINT ck_manual_correction_suggestion CHECK (
    CASE
        WHEN suggestion_status IS NOT DISTINCT FROM 'SUGGESTED'
        THEN suggestion_correct IS NOT NULL AND suggestion_reason IS NOT NULL
             AND suggestion_source IS NOT NULL AND suggestion_suspect IS NOT NULL
             AND suggested_at IS NOT NULL
        WHEN suggestion_status IS NOT DISTINCT FROM 'REQUESTED'
        THEN suggestion_source IS NULL AND suggested_at IS NULL
             AND (
                 (suggestion_correct IS NULL AND suggestion_reason IS NULL
                  AND suggestion_suspect IS NULL AND suggestion_detail IS NULL)
                 OR (suggestion_correct IS NOT NULL AND suggestion_reason IS NOT NULL
                     AND suggestion_suspect IS NOT NULL AND suggestion_detail IS NOT NULL)
             )
        ELSE suggestion_correct IS NULL AND suggestion_reason IS NULL AND suggestion_source IS NULL
             AND suggestion_suspect IS NULL AND suggestion_detail IS NULL AND suggested_at IS NULL
    END);
