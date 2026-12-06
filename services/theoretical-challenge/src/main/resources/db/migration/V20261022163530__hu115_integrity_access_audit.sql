-- HU115: conserva quien consulto la evidencia de integridad y cuando.
-- Es una bitacora: la app inserta y lee, no modifica una fila. Como toda tabla (HU20), solo puede
-- escribir deleted_at para la baja logica; no puede borrar ni cambiar quien ni cuando.
CREATE TABLE teoricos.integrity_access_audit (
    id UUID PRIMARY KEY,
    evaluation_id UUID NOT NULL REFERENCES teoricos.evaluation (id),
    actor_id VARCHAR(64) NOT NULL,
    accessed_at TIMESTAMPTZ NOT NULL,
    deleted_at TIMESTAMPTZ
);

CREATE INDEX ix_integrity_access_audit_evaluation
    ON teoricos.integrity_access_audit (evaluation_id, accessed_at);

REVOKE UPDATE ON teoricos.integrity_access_audit FROM "${app_user}";
GRANT UPDATE (deleted_at) ON teoricos.integrity_access_audit TO "${app_user}";

COMMENT ON TABLE teoricos.integrity_access_audit IS
    'Accesos docentes al detalle de evidencias de integridad.';
COMMENT ON COLUMN teoricos.integrity_access_audit.actor_id IS
    'Identificador del profesor o administrador autenticado por el gateway.';
COMMENT ON COLUMN teoricos.integrity_access_audit.accessed_at IS
    'Instante UTC en que se consulto el detalle de integridad.';
COMMENT ON COLUMN teoricos.integrity_access_audit.deleted_at IS
    'Marca de baja logica para conservar trazabilidad.';
