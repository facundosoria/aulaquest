-- Perfil de uso de IA de un intento (feedback formativo, version aiu-v1).
--
-- Se calcula al cerrar el intento a partir de la evidencia y se guarda para que la lectura del docente y del
-- alumno no lo recalcule. Es derivado: se puede reconstruir desde la evidencia, no entra en la nota y no pasa por
-- el Motor ni por llm_corrections. La organizacion se copia del intento persistido, nunca tiene valor por defecto.
-- Los intentos que cerraron antes de esta version no tienen fila: se calculan a pedido.
CREATE TABLE attempt_ai_usage_profile (
    attempt_id      varchar(36)  PRIMARY KEY REFERENCES attempts (attempt_id),
    organization_id uuid         NOT NULL,
    profile_version varchar(16)  NOT NULL,
    payload         jsonb        NOT NULL,
    computed_at     timestamptz  NOT NULL
);

CREATE INDEX idx_attempt_ai_usage_profile_org ON attempt_ai_usage_profile (organization_id);
