-- V60 re-corrección del profesor: la copia de la entrega con las sugerencias de una revisión publicada,
-- corrida de nuevo para ver la nota que sacaría. (V59 la usa otro PR abierto; por eso va en V60.)
--
-- La tabla es aparte de engine_corrections: una re-corrección nunca cambia la corrección del intento,
-- ni la nota, ni se publica al Motor, y el alumno no la ve. En la fase 1 corre en local y la fila queda
-- con snapshot_repo, snapshot_sha y sandbox_execution_id en null; la fase 2 los completa.

CREATE TABLE attempt_regrades (
    regrade_id            uuid PRIMARY KEY,
    attempt_id            varchar(36) NOT NULL,
    code_review_id        uuid NOT NULL,
    base_correction_id    uuid,
    submitted_sha         varchar(40) NOT NULL,
    applied_comment_ids   text NOT NULL,
    snapshot_repo         varchar(255),
    snapshot_sha          varchar(64),
    sandbox_execution_id  varchar(255),
    status                varchar(16) NOT NULL CHECK (status IN ('PENDING', 'COMPLETED', 'NO_COMPILE', 'ERROR')),
    quality               numeric(5,2) CHECK (quality >= 0 AND quality <= 100),
    verdict               varchar(32),
    feedback              text,
    error_reason          varchar(32),
    requested_by          varchar(64) NOT NULL,
    requested_at          timestamptz NOT NULL,
    completed_at          timestamptz,
    CONSTRAINT fk_attempt_regrades_review FOREIGN KEY (code_review_id)
        REFERENCES attempt_code_reviews (review_id)
);

-- Las re-correcciones de un intento se listan de la más nueva a la más vieja.
CREATE INDEX ix_attempt_regrades_attempt
    ON attempt_regrades (attempt_id, requested_at);

-- Un mismo despacho al sandbox no puede asociarse a dos re-correcciones (fase 2).
CREATE UNIQUE INDEX ux_attempt_regrades_sandbox_execution
    ON attempt_regrades (sandbox_execution_id) WHERE sandbox_execution_id IS NOT NULL;
