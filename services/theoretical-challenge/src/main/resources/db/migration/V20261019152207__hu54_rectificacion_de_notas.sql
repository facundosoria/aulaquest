-- V20261019152207: HU54 - Rectificacion de una nota ya informada al motor (contrato G04-Motor v0.4).
--
-- 1. evaluation.grade_revision: la revision academica vigente de la nota (§3 del contrato). La
--    primera nota que se le informa al motor es la 1 y cada cambio posterior suma uno. Las filas
--    existentes quedan en 1: su conciliacion con el motor es parte del corte de historicos (§11).
-- 2. grade_rectification: un asiento inmutable por cada cambio de nota final (§4.2). Su id es el
--    audit_id que viaja en CHALLENGE_GRADE_RECTIFIED. Guarda el detalle por pregunta tal como
--    quedo, asi la revision explica la nota aunque despues cambie el detalle vigente.
--
-- CI-69: NUMERIC(5, 2) de 0 a 100. CI-76: timestamptz.

ALTER TABLE teoricos.evaluation ADD COLUMN IF NOT EXISTS grade_revision INTEGER NOT NULL DEFAULT 1;

ALTER TABLE teoricos.evaluation ADD CONSTRAINT ck_evaluation_grade_revision CHECK (grade_revision >= 1);

CREATE TABLE IF NOT EXISTS teoricos.grade_rectification (
    id               UUID          PRIMARY KEY,
    evaluation_id    UUID          NOT NULL REFERENCES teoricos.evaluation(id) ON DELETE RESTRICT,
    grade_revision   INTEGER       NOT NULL,
    previous_grade   NUMERIC(5, 2) NOT NULL,
    new_grade        NUMERIC(5, 2) NOT NULL,
    origin           VARCHAR(30)   NOT NULL,
    reason           TEXT          NOT NULL,
    actor_id         VARCHAR(64)   NOT NULL,
    recalculation_id UUID,
    items_snapshot   TEXT          NOT NULL,
    rectified_at     TIMESTAMPTZ   NOT NULL,
    -- La revision 1 es la primera nota: nunca es una rectificacion.
    CONSTRAINT ck_grade_rectification_revision CHECK (grade_revision >= 2),
    CONSTRAINT ck_grade_rectification_previous_grade CHECK (previous_grade >= 0 AND previous_grade <= 100),
    CONSTRAINT ck_grade_rectification_new_grade CHECK (new_grade >= 0 AND new_grade <= 100),
    -- Una rectificacion cambia la nota: si no cambia, no hay asiento (§3.1).
    CONSTRAINT ck_grade_rectification_changes_grade CHECK (new_grade <> previous_grade),
    CONSTRAINT ck_grade_rectification_reason CHECK (length(trim(reason)) > 0),
    CONSTRAINT ck_grade_rectification_origin CHECK (origin IN ('RECALCULATION', 'MANUAL_UPDATE')),
    -- Dos confirmaciones concurrentes no pueden tomar la misma revision.
    CONSTRAINT uq_grade_rectification_revision UNIQUE (evaluation_id, grade_revision)
);

-- Inmutable como correction_history (HU34-CA3): la app inserta y lee, nunca modifica.
REVOKE UPDATE ON teoricos.grade_rectification FROM "${app_user}";
