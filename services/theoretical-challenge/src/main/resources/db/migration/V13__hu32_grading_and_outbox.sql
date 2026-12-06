-- =============================================================================
-- HU32: Correccion automatica de los cuatro tipos objetivos
-- =============================================================================
-- 1. evaluation_item: el detalle por pregunta, con el puntaje asignado y el
--    obtenido. #198 le va a sumar quien corrigio; no va ahora.
-- 2. outbox_event: la fila de TEORICO_CORREGIDO, escrita en la misma
--    transaccion que la evaluacion. Las columnas son las del patron del G02
--    que adopto la plataforma (topic_destino e intentos quedan en castellano
--    a proposito) y van todas desde ahora: agregar una despues es migrar una
--    tabla que ya tiene eventos escritos.
--
-- No hay columna de aprobado: el umbral lo conoce el G09. Nosotros devolvemos la
-- nota y el decide si aprueba.
-- CI-69: los puntajes son NUMERIC(5,2), igual que content_items.points.
-- CI-76: todas las marcas de tiempo son timestamptz.
-- No hace falta GRANT: V2 dejo ALTER DEFAULT PRIVILEGES para el usuario de la app.
-- =============================================================================

CREATE TABLE IF NOT EXISTS teoricos.evaluation_item (
    id                  BIGSERIAL       PRIMARY KEY,
    evaluation_id       UUID            NOT NULL REFERENCES teoricos.evaluation(id) ON DELETE CASCADE,
    content_item_id     BIGINT          NOT NULL REFERENCES teoricos.content_items(id) ON DELETE RESTRICT,
    points_assigned     NUMERIC(5,2)    NOT NULL,
    points_obtained     NUMERIC(5,2)    NOT NULL,
    CONSTRAINT uq_evaluation_item UNIQUE (evaluation_id, content_item_id),
    CONSTRAINT ck_evaluation_item_points CHECK (points_obtained >= 0 AND points_obtained <= points_assigned)
);

CREATE TABLE IF NOT EXISTS teoricos.outbox_event (
    outbox_id           UUID            PRIMARY KEY,
    event_id            UUID            NOT NULL UNIQUE,
    event_type          VARCHAR(64)     NOT NULL,
    aggregate_type      VARCHAR(64)     NOT NULL,
    aggregate_id        VARCHAR(64)     NOT NULL,
    topic_destino       VARCHAR(255)    NOT NULL,
    kafka_key           VARCHAR(255)    NOT NULL,
    payload             JSONB           NOT NULL,
    status              VARCHAR(16)     NOT NULL,
    intentos            INTEGER         NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ     NOT NULL,
    published_at        TIMESTAMPTZ,
    CONSTRAINT ck_outbox_event_status CHECK (status IN ('PENDIENTE', 'PUBLICADO', 'FALLIDO'))
);

-- El poller lee los PENDIENTE del mas viejo al mas nuevo.
CREATE INDEX IF NOT EXISTS idx_outbox_event_status_created_at ON teoricos.outbox_event(status, created_at);
