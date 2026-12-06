-- Invitacion masiva a cohortes. El padron pasa a ser solo mail: el legajo es
-- opcional y el mail identifica a la fila. Cada fila lleva ademas el estado de
-- su invitacion, que es lo que muestra el panel del profesor.

-- Un mail repetido en una cohorte rompe el indice unico de mas abajo. Se
-- conserva la fila que ya fue reclamada por un alumno y, entre las demas, la
-- mas antigua; las otras se dan de baja logica (el audit guarda el snapshot).
UPDATE student_roster r
SET is_active = FALSE,
    last_updated_datetime = CURRENT_TIMESTAMP
FROM (
    SELECT id,
           ROW_NUMBER() OVER (
               PARTITION BY course_cohort_id, LOWER(institutional_email)
               ORDER BY (student_id IS NULL), created_datetime, id
           ) AS position
    FROM student_roster
    WHERE is_active = TRUE
) duplicated
WHERE r.id = duplicated.id
  AND duplicated.position > 1;

ALTER TABLE student_roster ALTER COLUMN student_number DROP NOT NULL;

CREATE UNIQUE INDEX uq_student_roster_active_email
    ON student_roster (course_cohort_id, LOWER(institutional_email))
    WHERE is_active = TRUE;

ALTER TABLE student_roster
    ADD COLUMN invitation_status VARCHAR(20) NOT NULL DEFAULT 'NOT_INVITED'
        CHECK (invitation_status IN (
            'NOT_INVITED', 'PENDING_SEND', 'QUEUED', 'SENT', 'FAILED',
            'BOUNCED', 'REGISTERED', 'ENROLLED', 'LOCKED', 'SKIPPED')),
    ADD COLUMN invitation_kind VARCHAR(10)
        CHECK (invitation_kind IN ('EXISTING', 'NEW', 'RESUME')),
    ADD COLUMN skip_reason VARCHAR(30),
    ADD COLUMN invited_at TIMESTAMPTZ,
    ADD COLUMN last_sent_at TIMESTAMPTZ,
    ADD COLUMN link_expires_at TIMESTAMPTZ,
    ADD COLUMN registered_at TIMESTAMPTZ,
    ADD COLUMN bounced_at TIMESTAMPTZ,
    ADD COLUMN alerted_at TIMESTAMPTZ,
    ADD COLUMN bounce_reason VARCHAR(255),
    ADD COLUMN send_attempts INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN last_batch_id UUID,
    ADD COLUMN last_batch_resend BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN last_attempt_at TIMESTAMPTZ,
    ADD COLUMN last_mail_event_id UUID;

-- Un alumno que ya reclamo su fila esta matriculado: no se lo vuelve a invitar.
UPDATE student_roster
SET invitation_status = 'ENROLLED'
WHERE student_id IS NOT NULL;

CREATE INDEX idx_student_roster_invitation_status
    ON student_roster (course_cohort_id, invitation_status);

CREATE INDEX idx_student_roster_last_sent
    ON student_roster (course_cohort_id, last_sent_at);

COMMENT ON COLUMN student_roster.invitation_status IS
    'Estado de la invitacion de la fila. Solo avanza; ver InvitationTransitions.';
COMMENT ON COLUMN student_roster.skip_reason IS
    'Motivo por el que Usuarios no invito a la fila (NOT_A_STUDENT, DEACTIVATED).';
COMMENT ON COLUMN student_roster.link_expires_at IS
    'Vencimiento real del link, tal como lo informa Usuarios en COHORT_INVITATIONS_CLASSIFIED.';
COMMENT ON COLUMN student_roster.last_batch_id IS
    'Lote E1 en que se publico por ultima vez la fila; el reintento reutiliza el mismo.';
COMMENT ON COLUMN student_roster.last_batch_resend IS
    'Si el lote era un reenvio; el reintento del job conserva el valor para no cambiar lo que se pidio.';
COMMENT ON COLUMN student_roster.last_attempt_at IS
    'Ultima vez que se intento publicar la invitacion; el job reintenta pasado un plazo.';
COMMENT ON COLUMN student_roster.last_mail_event_id IS
    'Ultimo mail del que se acepta un resultado MAIL_DELIVERY_RESULT para la fila.';

-- Idempotencia de los eventos que cambian el estado de una fila. Un evento puede
-- traer varias filas (E2), por eso la clave es el par (evento, fila).
CREATE TABLE processed_invitation_events (
    event_id UUID NOT NULL,
    roster_entry_id UUID NOT NULL,
    event_type VARCHAR(50) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (event_id, roster_entry_id)
);

CREATE INDEX idx_processed_invitation_events_entry
    ON processed_invitation_events (roster_entry_id);
