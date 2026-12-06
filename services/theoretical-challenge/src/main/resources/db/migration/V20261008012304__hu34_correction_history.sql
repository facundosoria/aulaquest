-- V20261008012304: HU34 - Historial auditado de correcciones manuales (CA1, CA3, Task #4793, #4796).
--
-- Toda correccion manual asienta una fila de auditoria inmutable: profesor, fecha,
-- nota anterior (NULL en la primera correccion), nota nueva y motivo.
--
-- CI-76: timestamptz para created_at.
-- CI-69: NUMERIC(5, 2) de 0 a 100 para notas.
-- CA3 / Task #4796: el historial es inmutable; se revoca UPDATE a la app para garantizarlo
-- a nivel motor de base de datos (DELETE ya esta revocado por HU20).

CREATE TABLE IF NOT EXISTS teoricos.correction_history (
    id                  BIGSERIAL       PRIMARY KEY,
    manual_correction_id UUID           NOT NULL REFERENCES teoricos.manual_correction(id) ON DELETE RESTRICT,
    teacher_id          VARCHAR(64)     NOT NULL,
    previous_points     NUMERIC(5, 2),
    new_points          NUMERIC(5, 2)   NOT NULL,
    reason              TEXT,
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_correction_history_previous_points
        CHECK (previous_points IS NULL OR (previous_points >= 0 AND previous_points <= 100)),
    CONSTRAINT ck_correction_history_new_points
        CHECK (new_points >= 0 AND new_points <= 100)
);

CREATE INDEX IF NOT EXISTS idx_correction_history_manual_correction_id
    ON teoricos.correction_history(manual_correction_id);

-- Inmutabilidad estricta (HU34-CA3 / Task #4796): el usuario de aplicacion solo puede
-- insertar y leer el historial; ninguna modificacion de filas esta permitida.
REVOKE UPDATE ON teoricos.correction_history FROM "${app_user}";
