-- V20261116120000: levantar una anulacion de integridad al rectificar la nota de un intento anulado.
--
-- integrity_flag_resolution (HU116) es un asiento inmutable: la app no puede cambiar ninguna de sus
-- columnas (ver IntegrityResolutionMigrationPostgresTest). Por eso el levantamiento no la modifica: es
-- una fila nueva, en esta bitacora, que apunta a la resolucion ANNUL_* levantada y a la rectificacion
-- (grade_rectification) que la levanto. Una resolucion tiene como mucho un levantamiento (UNIQUE).
-- Quien y cuando quedan en lifted_by y lifted_at. La app solo inserta y lee; la baja logica (HU20)
-- es el unico UPDATE permitido.
--
-- La nota no se restaura: el levantamiento solo saca la anulacion vigente, los puntajes en cero quedan
-- como los dejo el profesor.

CREATE TABLE IF NOT EXISTS teoricos.integrity_annulment_lift (
    id               UUID          PRIMARY KEY,
    resolution_id    UUID          NOT NULL REFERENCES teoricos.integrity_flag_resolution (id) ON DELETE RESTRICT,
    rectification_id UUID          NOT NULL REFERENCES teoricos.grade_rectification (id) ON DELETE RESTRICT,
    lifted_by        VARCHAR(64)   NOT NULL,
    lifted_at        TIMESTAMPTZ   NOT NULL,
    deleted_at       TIMESTAMPTZ,
    CONSTRAINT uq_integrity_annulment_lift_resolution UNIQUE (resolution_id)
);

CREATE INDEX IF NOT EXISTS ix_integrity_annulment_lift_rectification
    ON teoricos.integrity_annulment_lift (rectification_id);

REVOKE UPDATE ON teoricos.integrity_annulment_lift FROM "${app_user}";
GRANT UPDATE (deleted_at) ON teoricos.integrity_annulment_lift TO "${app_user}";

COMMENT ON TABLE teoricos.integrity_annulment_lift IS
    'Levantamiento de una anulacion de integridad (ANNUL_ITEM / ANNUL_ATTEMPT) al rectificar la nota del intento; inmutable.';
COMMENT ON COLUMN teoricos.integrity_annulment_lift.lifted_by IS
    'Profesor que rectifico la nota, tal como lo trajo el gateway.';
COMMENT ON COLUMN teoricos.integrity_annulment_lift.lifted_at IS
    'Instante UTC en que se levanto la anulacion.';
