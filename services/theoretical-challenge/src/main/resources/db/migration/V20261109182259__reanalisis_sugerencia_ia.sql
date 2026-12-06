-- V20261109182259: re-analisis de la sugerencia de la IA (contrato comun LLM / Teoricos / front).
--
-- El profesor puede pedirle a la IA que rehaga el analisis de una respuesta abierta de la cola, con o sin
-- una aclaracion propia. El pedido es asincrono: queda marcado aca y el barrido de la HU91 lo manda al
-- Tema 07 con una clave nueva por re-analisis. La sugerencia anterior se sigue mostrando y solo se
-- reemplaza si el re-analisis sale bien (ai_outcome APPLIED).
--
-- El estado del re-analisis es aparte de suggestion_status a proposito: REQUESTED de la sugerencia con
-- datos guardados es el respaldo lexico de la HU91, y el cierre de la HU96 asienta solo lo que esta en
-- SUGGESTED. Mientras se re-analiza, suggestion_status no cambia.
--
-- CI-76: timestamptz. HU20: no se borra nada. Los permisos de la tabla nueva salen de
-- ALTER DEFAULT PRIVILEGES (V2).

-- 1. Estados del re-analisis. Tabla de referencia y no un CHECK, como suggestion_statuses
--    (CONTRIBUTING.md, seccion 8).
--    REQUESTED: se pidio y el barrido todavia no trajo un resultado valido.
--    COMPLETED: la sugerencia actual salio del ultimo re-analisis.
--    FAILED:    el ultimo re-analisis fallo; se conserva la sugerencia anterior.
CREATE TABLE IF NOT EXISTS teoricos.reanalysis_statuses (
    code VARCHAR(16) PRIMARY KEY
);

INSERT INTO teoricos.reanalysis_statuses (code) VALUES
    ('REQUESTED'),
    ('COMPLETED'),
    ('FAILED')
ON CONFLICT (code) DO NOTHING;

-- 2. El re-analisis, en la respuesta de la cola. Sin estado: nunca se pidio (o se descarto porque la
--    respuesta dejo de esperar). reanalysis_count cuenta los pedidos, para el tope y para la clave de
--    idempotencia de cada uno. reanalysis_requested_at marca cuando rendirse; reanalysis_attempted_at
--    ordena los reintentos del barrido. reanalysis_context es la aclaracion del profesor: no va a logs
--    ni al alumno, y el Tema 07 la trata como texto no confiable.
ALTER TABLE teoricos.manual_correction
    ADD COLUMN IF NOT EXISTS reanalysis_status       VARCHAR(16),
    ADD COLUMN IF NOT EXISTS reanalysis_count        INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS reanalysis_requested_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS reanalysis_attempted_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS reanalysis_requested_by VARCHAR(64),
    ADD COLUMN IF NOT EXISTS reanalysis_context      TEXT;

ALTER TABLE teoricos.manual_correction
    ADD CONSTRAINT fk_manual_correction_reanalysis_status
        FOREIGN KEY (reanalysis_status) REFERENCES teoricos.reanalysis_statuses (code);

-- Un re-analisis en curso siempre sabe desde cuando: de ahi se cuenta el plazo para rendirse.
ALTER TABLE teoricos.manual_correction ADD CONSTRAINT ck_manual_correction_reanalysis_requested
    CHECK (reanalysis_status IS DISTINCT FROM 'REQUESTED' OR reanalysis_requested_at IS NOT NULL);

ALTER TABLE teoricos.manual_correction ADD CONSTRAINT ck_manual_correction_reanalysis_count
    CHECK (reanalysis_count >= 0);

-- La aclaracion llega recortada y con hasta 1000 caracteres; la base no acepta una mas larga.
ALTER TABLE teoricos.manual_correction ADD CONSTRAINT ck_manual_correction_reanalysis_context
    CHECK (reanalysis_context IS NULL OR char_length(reanalysis_context) BETWEEN 1 AND 1000);

-- El barrido busca los re-analisis en curso, que son pocos frente a toda la cola: primero los que
-- nunca se intentaron y despues los que se intentaron hace mas.
CREATE INDEX IF NOT EXISTS idx_manual_correction_reanalysis_requested
    ON teoricos.manual_correction (reanalysis_attempted_at NULLS FIRST, reanalysis_requested_at)
    WHERE reanalysis_status = 'REQUESTED' AND deleted_at IS NULL;
