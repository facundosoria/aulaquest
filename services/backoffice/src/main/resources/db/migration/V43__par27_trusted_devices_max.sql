-- V43__par27_trusted_devices_max.sql
-- Seeds PAR-27 (trusted_devices_max): maximum trusted devices per user, read by Users (T01).
-- Task: issue #220 (Tema 01). 0 turns the feature off; the API rejects anything that is not an
-- integer between 0 and 10 (bounds come from parameter_definition.validation_rules).
-- It is a SYSTEM parameter: the same value for the whole platform, not per course.
--
-- Like V34: ON CONFLICT DO NOTHING, so a PAR-27 an admin already changed does not go back to
-- version 1; T01 discards every version that is not greater than the one it holds.
-- The history only gets the v1 row when it is not there yet.

INSERT INTO administration.global_parameter (param_key, name, description, value, version, status, value_type, parameter_type, consumers, updated_by, updated_at)
VALUES
    ('PAR-27', 'Máximo de dispositivos de confianza', 'Máximo de dispositivos de confianza por usuario; 0 desactiva la función', '5'::jsonb, 1, 'CONFIRMED', 'INTEGER', 'SYSTEM', 'T01', 'SYSTEM_SEED', CURRENT_TIMESTAMP)
ON CONFLICT (param_key) DO NOTHING;

INSERT INTO administration.global_parameter_history (param_key, value, version, reason, updated_by, updated_at)
SELECT param_key, value, version, 'SYSTEM_SEED', updated_by, updated_at
FROM administration.global_parameter
WHERE param_key = 'PAR-27'
  AND NOT EXISTS (
    SELECT 1 FROM administration.global_parameter_history h
    WHERE h.param_key = administration.global_parameter.param_key AND h.version = 1
  );

INSERT INTO administration.parameter_definition (
    param_key, name, description, owner_microservice, parameter_type, value_type, validation_rules, default_value, status, created_by, created_at
)
VALUES
    ('PAR-27', 'Máximo de dispositivos de confianza', 'Máximo de dispositivos de confianza por usuario; 0 desactiva la función',
     'T01_USERS', 'SYSTEM', 'INTEGER',
     '{"min": 0, "max": 10}'::jsonb,
     '5'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP)
ON CONFLICT (param_key) DO NOTHING;
