-- HU117: registra cada contacto del profesor con el alumno desde una alerta de integridad.
-- Usa baja logica HU20. El mensaje viaja al alumno por notificacion; no se expone en las lecturas del alumno.
CREATE TABLE teoricos.integrity_contact (
    id UUID PRIMARY KEY,
    flag_id UUID NOT NULL REFERENCES teoricos.integrity_flag (id),
    evaluation_id UUID NOT NULL REFERENCES teoricos.evaluation (id),
    actor_id VARCHAR(64) NOT NULL,
    message VARCHAR(500) NOT NULL CHECK (char_length(message) BETWEEN 1 AND 500),
    created_at TIMESTAMPTZ NOT NULL,
    deleted_at TIMESTAMPTZ
);

CREATE INDEX ix_integrity_contact_flag
    ON teoricos.integrity_contact (flag_id) WHERE deleted_at IS NULL;

COMMENT ON TABLE teoricos.integrity_contact IS
    'Contactos del profesor con el alumno por una alerta de integridad; historial, sin efecto sobre la nota.';
COMMENT ON COLUMN teoricos.integrity_contact.actor_id IS
    'Profesor (o administrador) que envio el contacto, tal como lo informa el gateway.';
COMMENT ON COLUMN teoricos.integrity_contact.message IS
    'Texto que el profesor le escribe al alumno, de 1 a 500 caracteres.';
