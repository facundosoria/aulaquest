-- V20261005193212: HU36 - cola de correccion manual de respuestas abiertas (CA1, CA2).
--
-- La nota de cada pregunta vive en evaluation_item (HU33): una pregunta espera al profesor
-- mientras su fila esta en PENDING. Esta tabla solo le da a cada una el id que ve el
-- profesor. El id de evaluation_item es correlativo y delataria que dos respuestas son del
-- mismo alumno; un UUID al azar no sale de ningun dato del alumno ni del intento (HU56, CI-75).
--
-- corrected_by y corrected_at dicen quien corrigio y cuando: van juntos o ninguno.
-- CI-76: timestamptz. HU20: baja logica con deleted_at.
-- No hace falta GRANT: V2 dejo ALTER DEFAULT PRIVILEGES para el usuario de la app.
CREATE TABLE IF NOT EXISTS teoricos.manual_correction (
    id                  UUID            PRIMARY KEY,
    evaluation_item_id  BIGINT          NOT NULL REFERENCES teoricos.evaluation_item(id) ON DELETE RESTRICT,
    created_at          TIMESTAMPTZ     NOT NULL,
    corrected_by        VARCHAR(64),
    corrected_at        TIMESTAMPTZ,
    deleted_at          TIMESTAMPTZ,
    CONSTRAINT uq_manual_correction UNIQUE (evaluation_item_id),
    CONSTRAINT ck_manual_correction_corrected CHECK (
        (corrected_by IS NULL AND corrected_at IS NULL)
        OR (corrected_by IS NOT NULL AND corrected_at IS NOT NULL))
);

-- La cola entra por las preguntas de los contenidos del profesor y busca su detalle PENDING:
-- el indice parcial solo guarda lo que espera nota, que es poco frente a todo el detalle.
-- El cruce con manual_correction usa el indice de uq_manual_correction.
CREATE INDEX IF NOT EXISTS idx_evaluation_item_pending
    ON teoricos.evaluation_item(content_item_id) WHERE status = 'PENDING' AND deleted_at IS NULL;

-- Las preguntas que HU33 ya dejo PENDING antes de esta migracion entran a la cola igual.
INSERT INTO teoricos.manual_correction (id, evaluation_item_id, created_at)
SELECT gen_random_uuid(), ei.id, COALESCE(e.closed_at, e.created_at)
FROM teoricos.evaluation_item ei
JOIN teoricos.evaluation e ON e.id = ei.evaluation_id
WHERE ei.status = 'PENDING'
  AND ei.deleted_at IS NULL
  AND e.deleted_at IS NULL
ON CONFLICT (evaluation_item_id) DO NOTHING;
