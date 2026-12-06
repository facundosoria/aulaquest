-- V7__global_parameter_history.sql
-- Creación de la tabla de historial de parámetros globales y carga del estado inicial
-- Tarea: US-01 (equipo)

CREATE TABLE IF NOT EXISTS administration.global_parameter_history (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    param_key VARCHAR(50) NOT NULL,
    value JSONB NOT NULL,
    version INTEGER NOT NULL,
    reason TEXT NOT NULL,
    updated_by VARCHAR(100),
    updated_at TIMESTAMP WITHOUT TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_global_parameter_history_key ON administration.global_parameter_history(param_key);
CREATE INDEX IF NOT EXISTS idx_global_parameter_history_key_version ON administration.global_parameter_history(param_key, version);

-- Cargar la versión inicial de cada parámetro existente en el historial
INSERT INTO administration.global_parameter_history (param_key, value, version, reason, updated_by, updated_at)
SELECT param_key, value, version, 'SYSTEM_SEED', updated_by, updated_at
FROM administration.global_parameter;
