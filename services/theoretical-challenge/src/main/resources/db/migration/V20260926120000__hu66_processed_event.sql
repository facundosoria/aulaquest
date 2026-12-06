-- V20260926120000: HU66 - eventos del bus ya procesados.
--
-- El contrato de la plataforma entrega al menos una vez: el mismo sobre puede llegar
-- dos veces. Guardar su eventId hace que el segundo no toque nada (CA3). No hace
-- falta GRANT: V2 dejo ALTER DEFAULT PRIVILEGES para el usuario de la app.
CREATE TABLE IF NOT EXISTS teoricos.processed_event (
    event_id        UUID            PRIMARY KEY,
    event_type      VARCHAR(64)     NOT NULL,
    processed_at    TIMESTAMPTZ     NOT NULL
);
