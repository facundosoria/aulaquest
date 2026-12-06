-- P0 outbox resiliencia: backoff durable entre reintentos.
-- next_attempt_at null = elegible de inmediato; una fecha futura pospone el próximo intento.
ALTER TABLE outbox_event ADD COLUMN next_attempt_at TIMESTAMP WITH TIME ZONE;

-- Cubre el sondeo por estado y vencimiento sin escanear toda la tabla.
CREATE INDEX ix_outbox_event_due ON outbox_event (status, next_attempt_at, created_at);
