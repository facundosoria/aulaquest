-- US-08/09: justificacion de la decision del profesor sobre una matricula.
-- Una matricula fuera del padron (enrollment_type = 'INVITATION_CODE') nace
-- PENDING y solo puede resolverse con un motivo escrito por el profesor,
-- tanto al validarla por excepcion como al rechazarla (RF-USR-05g y 05h).
-- La auditoria de enrollment es generica (to_jsonb de la fila), por lo que
-- esta columna queda registrada en enrollment_audit sin cambios adicionales.

ALTER TABLE enrollment ADD COLUMN decision_reason VARCHAR(500);

COMMENT ON COLUMN enrollment.decision_reason IS
    'Motivo obligatorio registrado por el profesor al validar por excepcion o rechazar';
