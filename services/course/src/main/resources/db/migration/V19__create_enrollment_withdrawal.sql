-- US-10: baja auditada de matricula.
--
-- La baja no borra la matricula: la deja con is_active = false y registra
-- aca quien la hizo, cuando y por que. Una misma matricula puede tener mas de
-- una baja en el tiempo (si se reactiva y se vuelve a dar de baja), por eso no
-- hay indice unico por enrollment_id.
CREATE TABLE enrollment_withdrawal (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    enrollment_id UUID NOT NULL REFERENCES enrollment(id),
    reason VARCHAR(500) NOT NULL,
    performed_by_user UUID NOT NULL,
    withdrawal_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID
);

-- Historial de bajas de una matricula.
CREATE INDEX idx_enrollment_withdrawal_enrollment ON enrollment_withdrawal (enrollment_id);

-- Auditoria generica (misma estrategia que V2).
CREATE TABLE enrollment_withdrawal_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);

CREATE TRIGGER trg_enrollment_withdrawal_audit
    AFTER INSERT OR UPDATE OR DELETE ON enrollment_withdrawal
    FOR EACH ROW EXECUTE FUNCTION audit_operational_row();
