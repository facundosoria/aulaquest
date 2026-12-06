-- HU113: conserva los hechos recibidos y las alertas que el docente revisara.
-- Ambas tablas usan baja logica HU20; los eventos y su evidencia no se exponen al alumno.
-- Los tipos de evento, los codigos de alerta y sus estados son conjuntos que otras HU van a
-- ampliar (reglas nuevas, estados de HU116/HU117): van en tablas de referencia con INSERT
-- aditivo en lugar de CHECK (CONTRIBUTING §8).
CREATE TABLE teoricos.telemetry_event_type (
    code VARCHAR(32) PRIMARY KEY
);

INSERT INTO teoricos.telemetry_event_type (code) VALUES
    ('VISIBILITY_HIDDEN'), ('VISIBILITY_VISIBLE'), ('WINDOW_BLUR'), ('WINDOW_FOCUS'),
    ('PASTE'), ('COPY'), ('INPUT_DELTA'), ('ANSWER_SNAPSHOT');

CREATE TABLE teoricos.integrity_flag_code (
    code VARCHAR(32) PRIMARY KEY
);

INSERT INTO teoricos.integrity_flag_code (code) VALUES
    ('EXTERNAL_PASTE'), ('INSERTION_BURST'), ('LEFT_EXAM'), ('ANSWER_AFTER_LEAVING'),
    ('STATEMENT_COPIED'), ('TYPING_TOO_FAST');

CREATE TABLE teoricos.integrity_flag_status (
    code VARCHAR(16) PRIMARY KEY
);

INSERT INTO teoricos.integrity_flag_status (code) VALUES
    ('OPEN'), ('CONTACTED'), ('DISMISSED'), ('CONFIRMED');

CREATE TABLE teoricos.attempt_telemetry_event (
    id UUID PRIMARY KEY,
    attempt_id UUID NOT NULL REFERENCES teoricos.draft_attempt (delivery_id),
    seq BIGINT NOT NULL CHECK (seq >= 0),
    type VARCHAR(32) NOT NULL REFERENCES teoricos.telemetry_event_type (code),
    client_ts TIMESTAMPTZ NOT NULL,
    server_ts TIMESTAMPTZ NOT NULL,
    item_version_id BIGINT,
    data JSONB NOT NULL,
    deleted_at TIMESTAMPTZ,
    CONSTRAINT uq_attempt_telemetry_event_attempt_seq UNIQUE (attempt_id, seq)
);

CREATE TABLE teoricos.integrity_flag (
    id UUID PRIMARY KEY,
    attempt_id UUID NOT NULL REFERENCES teoricos.draft_attempt (delivery_id),
    evaluation_id UUID REFERENCES teoricos.evaluation (id),
    item_version_id BIGINT NOT NULL,
    code VARCHAR(32) NOT NULL REFERENCES teoricos.integrity_flag_code (code),
    severity VARCHAR(16) NOT NULL CHECK (severity = 'REVIEW'),
    status VARCHAR(16) NOT NULL REFERENCES teoricos.integrity_flag_status (code),
    evidence JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    deleted_at TIMESTAMPTZ,
    CONSTRAINT uq_integrity_flag_attempt_item_code UNIQUE (attempt_id, item_version_id, code)
);

CREATE INDEX ix_integrity_flag_attempt_status
    ON teoricos.integrity_flag (attempt_id, status) WHERE deleted_at IS NULL;
CREATE INDEX ix_integrity_flag_evaluation
    ON teoricos.integrity_flag (evaluation_id) WHERE deleted_at IS NULL;

COMMENT ON COLUMN teoricos.attempt_telemetry_event.attempt_id IS
    'Intento del alumno; el UNIQUE (attempt_id, seq) también sirve de índice para leer el intento en orden.';
COMMENT ON TABLE teoricos.attempt_telemetry_event IS
    'Hechos de telemetría recibidos durante un intento; no se exponen en las lecturas del alumno.';
COMMENT ON COLUMN teoricos.attempt_telemetry_event.seq IS
    'Secuencia idempotente que asigna el cliente dentro del intento.';
COMMENT ON COLUMN teoricos.attempt_telemetry_event.client_ts IS
    'Instante UTC declarado por el cliente.';
COMMENT ON COLUMN teoricos.attempt_telemetry_event.server_ts IS
    'Instante UTC en que el servicio recibió el evento.';
COMMENT ON TABLE teoricos.integrity_flag IS
    'Alertas de integridad por pregunta, sujetas a revisión docente y sin efecto automático sobre la nota.';
COMMENT ON COLUMN teoricos.integrity_flag.evidence IS
    'Identificadores y secuencias de los eventos que sustentan la alerta.';
