-- ITG-03 / TRX-02: el cierre deja trabajo durable; el calculo corre fuera de su commit.
-- La tarea cuenta sus intentos y espera antes de reintentar, para que una que falla siempre
-- no se repita cada vuelta ni tape a las demas.
CREATE TABLE teoricos.integrity_evaluation_job (
    evaluation_id UUID PRIMARY KEY REFERENCES teoricos.evaluation(id) ON DELETE CASCADE,
    attempt_id UUID NOT NULL,
    organization_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    deleted_at TIMESTAMPTZ
);
-- El barrido busca por organizacion las tareas a las que ya les toca, de la que toca antes a la ultima.
CREATE INDEX ix_integrity_evaluation_due
    ON teoricos.integrity_evaluation_job (organization_id, next_attempt_at, evaluation_id)
    WHERE completed_at IS NULL AND deleted_at IS NULL;
