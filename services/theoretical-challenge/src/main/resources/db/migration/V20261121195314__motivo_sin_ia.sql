-- V20261121195314: avisos de IA no disponible (back de los avisos al profesor).
--
-- 1. Por que una respuesta abierta no tiene la correccion de la IA. Hasta ahora el motivo quedaba solo en el log y
--    en la metrica teoricos_llm_suggestions_total: la cola mostraba lo mismo para una respuesta en blanco, la IA
--    apagada, la key del docente sin saldo o un corte del modelo. Se guarda el ultimo motivo de cada intento
--    fallido y se mantiene al quedar sin sugerencia (UNAVAILABLE) o con la de terminos clave (SUGGESTED con
--    ai_outcome UNAVAILABLE). Nunca es el motivo interno del modelo (D20).
--    Tabla de referencia y no un CHECK, como suggestion_statuses (CONTRIBUTING.md, seccion 8).
--
-- 2. Re-analisis que el Tema 07 no aplico (ai_outcome NOT_APPLIED). Antes terminaba en FAILED, como un fallo de la
--    IA, aunque devolvia el pedido al tope. Ahora tiene su estado, para que el profesor lea "la IA no se aplico" y
--    no "no se pudo".
--
-- HU20: no se borra nada. Una respuesta guardada antes queda con el motivo en null: la vista lo muestra como
-- TECHNICAL.

CREATE TABLE IF NOT EXISTS teoricos.ai_unavailable_reasons (
    code VARCHAR(32) PRIMARY KEY
);

INSERT INTO teoricos.ai_unavailable_reasons (code) VALUES
    ('BLANK_ANSWER'),
    ('AI_DISABLED'),
    ('FUNCTION_OFF'),
    ('TEACHER_KEY_REQUIRED'),
    ('TEACHER_KEY_SUSPENDED'),
    ('TEACHER_KEY_NO_BALANCE'),
    ('USAGE_CAP'),
    ('TECHNICAL')
ON CONFLICT (code) DO NOTHING;

ALTER TABLE teoricos.manual_correction
    ADD COLUMN IF NOT EXISTS suggestion_unavailable_reason VARCHAR(32);

ALTER TABLE teoricos.manual_correction
    ADD CONSTRAINT fk_manual_correction_suggestion_unavailable_reason
        FOREIGN KEY (suggestion_unavailable_reason) REFERENCES teoricos.ai_unavailable_reasons (code);

INSERT INTO teoricos.reanalysis_statuses (code) VALUES
    ('NOT_APPLIED')
ON CONFLICT (code) DO NOTHING;
