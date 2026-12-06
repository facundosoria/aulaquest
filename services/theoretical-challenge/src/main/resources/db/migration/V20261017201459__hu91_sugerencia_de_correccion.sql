-- V20261017201459: HU91 - sugerencia del Tema 07 para las respuestas abiertas de la cola (#8456).
--
-- Cuando una evaluacion queda DEFERRED, Teoricos le pide al Tema 07 una sugerencia por cada
-- respuesta abierta pendiente: correcta o incorrecta, con su motivo. La sugerencia NO es una
-- nota: no va a evaluation_item.points_obtained, asi la respuesta sigue PENDING, la evaluacion
-- no se consolida ni se publica, y el alumno no la ve. La nota la pone siempre el profesor.
--
-- CI-76: timestamptz. CI-69: NUMERIC(5, 2) de 0 a 100. HU20: no se borra nada.
-- Los permisos de la tabla nueva salen de ALTER DEFAULT PRIVILEGES (V2).

-- 1. La cohorte del generador (D1 de HU91). El Tema 07 busca el material por cohorte y pedido de
--    generacion: la cohorte que se manda es la del pedido, que el front conoce al importar. Es
--    opcional mientras el importador no la mande: un item sin cohorte se trata como cargado a mano.
--    Una vez puesta no cambia; solo se completa la que faltaba al reimportar. Aca solo se impide una
--    cohorte sin origen.
ALTER TABLE teoricos.items ADD COLUMN IF NOT EXISTS origin_course_cohort_id UUID;

ALTER TABLE teoricos.items ADD CONSTRAINT ck_items_origin_cohort
    CHECK (origin_course_cohort_id IS NULL OR origin_generation_request_id IS NOT NULL);

-- 2. En que punto esta la sugerencia de cada respuesta. Tabla de referencia y no un CHECK, como
--    item_types (V20260924120000): otra HU puede sumar un estado con un INSERT sin reescribir la
--    lista (CONTRIBUTING.md, seccion 8).
--    REQUESTED:   se pidio y no hay respuesta todavia; el barrido la vuelve a pedir con la misma clave.
--    SUGGESTED:   el Tema 07 respondio y la sugerencia esta guardada.
--    UNAVAILABLE: el Tema 07 fallo (4xx, 5xx, timeout o ruta apagada); queda en la cola sin sugerencia.
--    NO_ORIGIN:   la pregunta no viene del generador; no se le pide nada al Tema 07 (D3 de HU91).
CREATE TABLE IF NOT EXISTS teoricos.suggestion_statuses (
    code VARCHAR(16) PRIMARY KEY
);

INSERT INTO teoricos.suggestion_statuses (code) VALUES
    ('REQUESTED'),
    ('SUGGESTED'),
    ('UNAVAILABLE'),
    ('NO_ORIGIN')
ON CONFLICT (code) DO NOTHING;

-- 3. La sugerencia, en la respuesta pendiente. Las filas encoladas antes de HU91 quedan sin estado:
--    nadie las pidio. El motivo se guarda tal como llega, sin CHECK, porque el Tema 07 puede sumar
--    valores sin avisar y uno desconocido se muestra como "revisar". El detalle (terminos hallados y
--    faltantes, cobertura, version del corrector) es solo para el profesor.
--    Dos horas distintas: suggestion_requested_at es el primer pedido y marca cuando rendirse;
--    suggestion_attempted_at es el ultimo intento y ordena el barrido, para que una respuesta que
--    falla siempre no quede primera en cada vuelta y tape a las demas.
ALTER TABLE teoricos.manual_correction
    ADD COLUMN IF NOT EXISTS suggestion_status       VARCHAR(16),
    ADD COLUMN IF NOT EXISTS suggestion_requested_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS suggestion_attempted_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS suggestion_correct      BOOLEAN,
    ADD COLUMN IF NOT EXISTS suggestion_reason       VARCHAR(64),
    ADD COLUMN IF NOT EXISTS suggestion_source       VARCHAR(32),
    ADD COLUMN IF NOT EXISTS suggestion_suspect      BOOLEAN,
    ADD COLUMN IF NOT EXISTS suggestion_detail       JSONB,
    ADD COLUMN IF NOT EXISTS suggested_at            TIMESTAMPTZ;

ALTER TABLE teoricos.manual_correction
    ADD CONSTRAINT fk_manual_correction_suggestion_status
        FOREIGN KEY (suggestion_status) REFERENCES teoricos.suggestion_statuses (code);

-- Todos los datos de la sugerencia estan si y solo si el estado es SUGGESTED.
ALTER TABLE teoricos.manual_correction ADD CONSTRAINT ck_manual_correction_suggestion CHECK (
    CASE WHEN suggestion_status IS NOT DISTINCT FROM 'SUGGESTED'
        THEN suggestion_correct IS NOT NULL AND suggestion_reason IS NOT NULL
             AND suggestion_source IS NOT NULL AND suggestion_suspect IS NOT NULL
             AND suggested_at IS NOT NULL
        ELSE suggestion_correct IS NULL AND suggestion_reason IS NULL AND suggestion_source IS NULL
             AND suggestion_suspect IS NULL AND suggestion_detail IS NULL AND suggested_at IS NULL
    END);

-- Toda respuesta con estado se pidio en algun momento.
ALTER TABLE teoricos.manual_correction ADD CONSTRAINT ck_manual_correction_suggestion_requested
    CHECK (suggestion_status IS NULL OR suggestion_requested_at IS NOT NULL);

-- El barrido busca lo que quedo pedido sin respuesta, que es poco frente a toda la cola: primero lo
-- que nunca se intento y despues lo que se intento hace mas.
CREATE INDEX IF NOT EXISTS idx_manual_correction_suggestion_requested
    ON teoricos.manual_correction (suggestion_attempted_at NULLS FIRST, suggestion_requested_at)
    WHERE suggestion_status = 'REQUESTED' AND deleted_at IS NULL;

-- 4. La sugerencia original en el historial (HU34, HU91-CA2): cada correccion guarda que se le habia
--    sugerido al profesor cuando decidio, aunque haya puesto otro puntaje. Sin sugerencia, las tres
--    columnas quedan en NULL, como en las filas anteriores a HU91. El historial sigue sin UPDATE.
ALTER TABLE teoricos.correction_history
    ADD COLUMN IF NOT EXISTS suggestion_correct BOOLEAN,
    ADD COLUMN IF NOT EXISTS suggestion_reason  VARCHAR(64),
    ADD COLUMN IF NOT EXISTS suggested_points   NUMERIC(5, 2);

ALTER TABLE teoricos.correction_history ADD CONSTRAINT ck_correction_history_suggestion CHECK (
    (suggestion_correct IS NULL AND suggestion_reason IS NULL AND suggested_points IS NULL)
    OR (suggestion_correct IS NOT NULL AND suggestion_reason IS NOT NULL
        AND suggested_points >= 0 AND suggested_points <= 100));
