-- V20261022163635: HU116 - Resolucion de alertas de integridad por el profesor.
--
-- 1. Origenes de rectificacion como tabla de referencia (CONTRIBUTING §8). El CHECK de
--    grade_rectification.origin (HU54) no se reescribe: se reemplaza por un FK a esta tabla, y
--    sumar un origen queda como INSERT aditivo. INTEGRITY es el que aporta esta HU.
-- 2. integrity_flag_resolution: asiento de cada resolucion de una alerta (HU116). Es inmutable:
--    la app inserta y lee, no modifica el contenido del asiento. Conserva la baja logica (HU20),
--    asi que el unico UPDATE permitido es sobre deleted_at.
--
-- CI-69: NUMERIC(5, 2) de 0 a 100. CI-76: timestamptz.

CREATE TABLE IF NOT EXISTS teoricos.rectification_origin (
    code VARCHAR(30) PRIMARY KEY
);

INSERT INTO teoricos.rectification_origin (code) VALUES
    ('RECALCULATION'),
    ('MANUAL_UPDATE'),
    ('INTEGRITY')
ON CONFLICT (code) DO NOTHING;

ALTER TABLE teoricos.grade_rectification
    DROP CONSTRAINT ck_grade_rectification_origin;

ALTER TABLE teoricos.grade_rectification
    ADD CONSTRAINT fk_grade_rectification_origin
        FOREIGN KEY (origin) REFERENCES teoricos.rectification_origin (code);

CREATE TABLE IF NOT EXISTS teoricos.integrity_flag_resolution (
    id            UUID          PRIMARY KEY,
    flag_id      UUID          NOT NULL REFERENCES teoricos.integrity_flag (id) ON DELETE RESTRICT,
    evaluation_id UUID         NOT NULL REFERENCES teoricos.evaluation (id) ON DELETE RESTRICT,
    action       VARCHAR(16)   NOT NULL,
    reason       TEXT,
    actor_id     VARCHAR(64)   NOT NULL,
    grade_before NUMERIC(5, 2),
    grade_after  NUMERIC(5, 2),
    resolved_at  TIMESTAMPTZ   NOT NULL,
    deleted_at   TIMESTAMPTZ,
    CONSTRAINT ck_integrity_flag_resolution_action
        CHECK (action IN ('DISMISS', 'ANNUL_ITEM', 'ANNUL_ATTEMPT')),
    -- Anular exige motivo; descartar puede llevarlo o no.
    CONSTRAINT ck_integrity_flag_resolution_reason
        CHECK (action = 'DISMISS' OR (reason IS NOT NULL AND length(trim(reason)) > 0)),
    CONSTRAINT ck_integrity_flag_resolution_grade_before
        CHECK (grade_before IS NULL OR (grade_before >= 0 AND grade_before <= 100)),
    CONSTRAINT ck_integrity_flag_resolution_grade_after
        CHECK (grade_after IS NULL OR (grade_after >= 0 AND grade_after <= 100))
);

CREATE INDEX IF NOT EXISTS ix_integrity_flag_resolution_evaluation
    ON teoricos.integrity_flag_resolution (evaluation_id) WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS ix_integrity_flag_resolution_flag
    ON teoricos.integrity_flag_resolution (flag_id) WHERE deleted_at IS NULL;

-- Inmutable (HU34-CA3 y HU54): el usuario de la app no modifica el asiento, solo puede dar de
-- baja logica la fila escribiendo deleted_at (HU20). DELETE ya esta revocado por HU20.
REVOKE UPDATE ON teoricos.integrity_flag_resolution FROM "${app_user}";
GRANT UPDATE (deleted_at) ON teoricos.integrity_flag_resolution TO "${app_user}";

COMMENT ON TABLE teoricos.integrity_flag_resolution IS
    'Asiento de cada resolucion docente de una alerta de integridad (descartar o anular); inmutable.';
COMMENT ON COLUMN teoricos.integrity_flag_resolution.grade_before IS
    'Nota de la evaluacion antes de la resolucion; NULL si el motor todavia no tenia nota.';
COMMENT ON TABLE teoricos.rectification_origin IS
    'Origenes validos de una rectificacion de nota (HU53, HU34, HU116).';
