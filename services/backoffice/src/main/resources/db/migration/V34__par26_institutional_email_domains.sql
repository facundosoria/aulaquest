-- V34__par26_institutional_email_domains.sql
-- Siembra PAR-26 (institutional_email_domains): dominios de mail institucional que Usuarios (T01)
-- acepta en el auto-registro. Tarea: issue #181 (Tema 01) · equipo.
-- Es el primer parametro cuyo valor es una lista (value_type ARRAY); la regla que lo valida en la
-- API es EmailDomainRules (lista no vacia de dominios en minuscula, sin repetidos).
--
-- Como V8 y V24: ON CONFLICT DO NOTHING, asi un PAR-26 que ya exista (un admin pudo haberlo
-- cambiado) no vuelve a la version 1; T01 descarta toda version que no sea mayor a la que tiene.
-- El historial solo suma la v1 si todavia no esta.

INSERT INTO administration.global_parameter (param_key, name, description, value, version, status, value_type, consumers, updated_by, updated_at)
VALUES
    ('PAR-26', 'Dominios de mail institucional', 'Dominios de mail aceptados en el auto-registro de usuarios', '["frc.utn.edu.ar"]'::jsonb, 1, 'CONFIRMED', 'ARRAY', 'T01', 'SYSTEM_SEED', CURRENT_TIMESTAMP)
ON CONFLICT (param_key) DO NOTHING;

INSERT INTO administration.global_parameter_history (param_key, value, version, reason, updated_by, updated_at)
SELECT param_key, value, version, 'SYSTEM_SEED', updated_by, updated_at
FROM administration.global_parameter
WHERE param_key = 'PAR-26'
  AND NOT EXISTS (
    SELECT 1 FROM administration.global_parameter_history h
    WHERE h.param_key = administration.global_parameter.param_key AND h.version = 1
  );
