-- P1 outbox resiliencia: entrega en dos fases con reclamo, vencimiento y DLT.
-- Un evento PROCESSING queda reservado por una instancia hasta locked_until; si la
-- instancia cae, el reclamo lo vuelve a tomar cuando el lock vence.
ALTER TABLE outbox_event ADD COLUMN locked_until TIMESTAMP WITH TIME ZONE;
ALTER TABLE outbox_event ADD COLUMN locked_by VARCHAR(100);

ALTER TABLE outbox_event DROP CONSTRAINT ck_outbox_event_status;
ALTER TABLE outbox_event ADD CONSTRAINT ck_outbox_event_status
    CHECK (status IN ('PENDING', 'PROCESSING', 'PUBLISHED', 'FAILED'));

-- Cubre el reclamo de PENDING vencidos y de PROCESSING con lock vencido.
CREATE INDEX ix_outbox_event_claim ON outbox_event (status, locked_until, next_attempt_at, created_at);
