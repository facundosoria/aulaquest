-- V8__global_parameter_registry_metadata.sql
-- Columnas status (CONFIRMED/CANDIDATE), value_type y consumers en administration.global_parameter
-- Seed de PAR-19 (30), PAR-20 (48), PAR-22 (3) y PAR-23 (15) como CANDIDATE con su fila v1 en global_parameter_history.
-- Tarea: S1 (equipo)

ALTER TABLE administration.global_parameter
    ADD COLUMN IF NOT EXISTS status VARCHAR(20) NOT NULL DEFAULT 'CONFIRMED',
    ADD COLUMN IF NOT EXISTS value_type VARCHAR(20) NOT NULL DEFAULT 'STRING',
    ADD COLUMN IF NOT EXISTS consumers TEXT;

-- Actualizar los tipos y consumidores de los 14 confirmados existentes (PAR-01..18 sin externos)
UPDATE administration.global_parameter SET value_type = 'OBJECT', consumers = 'T03' WHERE param_key = 'PAR-01';
UPDATE administration.global_parameter SET value_type = 'OBJECT', consumers = 'T03' WHERE param_key = 'PAR-02';
UPDATE administration.global_parameter SET value_type = 'INTEGER', consumers = 'T03' WHERE param_key = 'PAR-04';
UPDATE administration.global_parameter SET value_type = 'INTEGER', consumers = 'T03, T07' WHERE param_key = 'PAR-05';
UPDATE administration.global_parameter SET value_type = 'INTEGER', consumers = 'T02' WHERE param_key = 'PAR-08';
UPDATE administration.global_parameter SET value_type = 'OBJECT', consumers = 'T10' WHERE param_key = 'PAR-09';
UPDATE administration.global_parameter SET value_type = 'INTEGER', consumers = 'T07' WHERE param_key = 'PAR-10';
UPDATE administration.global_parameter SET value_type = 'INTEGER', consumers = 'T03' WHERE param_key = 'PAR-11';
UPDATE administration.global_parameter SET value_type = 'INTEGER', consumers = 'T03' WHERE param_key = 'PAR-13';
UPDATE administration.global_parameter SET value_type = 'OBJECT', consumers = 'T07' WHERE param_key = 'PAR-14';
UPDATE administration.global_parameter SET value_type = 'STRING', consumers = 'T07' WHERE param_key = 'PAR-15';
UPDATE administration.global_parameter SET value_type = 'INTEGER', consumers = 'T01' WHERE param_key = 'PAR-16';
UPDATE administration.global_parameter SET value_type = 'INTEGER', consumers = 'T01' WHERE param_key = 'PAR-17';
UPDATE administration.global_parameter SET value_type = 'INTEGER', consumers = 'T02' WHERE param_key = 'PAR-18';

-- Insertar candidatos PAR-19, PAR-20, PAR-22, PAR-23 segun PARAMETROS.md
INSERT INTO administration.global_parameter (param_key, name, description, value, version, status, value_type, consumers, updated_by, updated_at)
VALUES
    ('PAR-19', 'Penalidad por entrega tardía', 'Porcentaje de penalidad aplicado a la recompensa por entrega tardía', '30'::jsonb, 1, 'CANDIDATE', 'INTEGER', 'T05', 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-20', 'Ventana de gracia para entrega tardía', 'Horas disponibles para realizar una entrega tardía con penalidad', '48'::jsonb, 1, 'CANDIDATE', 'INTEGER', 'T05', 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-22', 'Límite de desafíos personalizados IA', 'Cantidad máxima diaria de desafíos personalizados generados por IA por alumno', '3'::jsonb, 1, 'CANDIDATE', 'INTEGER', 'T07', 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-23', 'Frescura máxima de lectura en analítica', 'Minutos máximos permitidos sin recibir eventos de un microservicio antes de alertar desactualización', '15'::jsonb, 1, 'CANDIDATE', 'INTEGER', 'T12', 'SYSTEM_SEED', CURRENT_TIMESTAMP)
ON CONFLICT (param_key) DO NOTHING;

-- Insertar fila v1 de los candidatos en el historial
INSERT INTO administration.global_parameter_history (param_key, value, version, reason, updated_by, updated_at)
SELECT param_key, value, version, 'SYSTEM_SEED', updated_by, updated_at
FROM administration.global_parameter
WHERE param_key IN ('PAR-19', 'PAR-20', 'PAR-22', 'PAR-23')
  AND NOT EXISTS (
    SELECT 1 FROM administration.global_parameter_history h
    WHERE h.param_key = administration.global_parameter.param_key AND h.version = 1
  );
