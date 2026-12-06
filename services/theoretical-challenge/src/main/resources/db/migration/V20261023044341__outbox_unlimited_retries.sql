-- Contrato G04-Motor v0.5, T4: ningun evento queda abandonado; todos conservan su identidad e historial.
ALTER TABLE teoricos.outbox_event
    ADD COLUMN next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

UPDATE teoricos.outbox_event SET next_attempt_at = created_at;
UPDATE teoricos.outbox_event SET status = 'PENDING' WHERE status = 'FAILED';

-- Se retira un estado del conjunto cerrado; no se agregan valores de otras HU.
ALTER TABLE teoricos.outbox_event DROP CONSTRAINT ck_outbox_event_status;
ALTER TABLE teoricos.outbox_event ADD CONSTRAINT ck_outbox_event_status
    CHECK (status IN ('PENDING', 'PUBLISHED'));

-- La consulta retiene sucesoras de una clave cuyo evento anterior esta esperando backoff.
CREATE INDEX idx_outbox_pending_key_created_at ON teoricos.outbox_event (kafka_key, created_at, next_attempt_at)
    WHERE status = 'PENDING' AND deleted_at IS NULL;
