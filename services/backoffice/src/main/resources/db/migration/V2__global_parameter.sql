-- V2__global_parameter.sql
-- Creación de la tabla de parámetros globales y seed inicial PAR-01..18 (excluyendo externos)
-- Tarea: US-01 T1 (equipo)

CREATE SCHEMA IF NOT EXISTS administration;

CREATE TABLE IF NOT EXISTS administration.global_parameter (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    param_key VARCHAR(50) NOT NULL UNIQUE,
    name VARCHAR(100) NOT NULL,
    description TEXT,
    value JSONB NOT NULL,
    version INTEGER NOT NULL DEFAULT 1,
    updated_by VARCHAR(100),
    updated_at TIMESTAMP WITHOUT TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_global_parameter_key ON administration.global_parameter(param_key);

-- Seed oficial PAR-01..18 (RF-CFG-04)
-- PAR-03, PAR-06, PAR-07 (T09 Mercado) y PAR-12 (Banco) son EXTERNOS y quedan excluidos.
INSERT INTO administration.global_parameter (param_key, name, description, value, version, updated_by, updated_at)
VALUES
    ('PAR-01', 'XP base por dificultad', 'XP base según dificultad (fácil, medio, difícil)', '{"easy": 100, "medium": 250, "hard": 500}'::jsonb, 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-02', 'XP de desafíos personalizados', 'XP otorgada por desafíos personalizados según complejidad', '{"low": 10, "medium": 20, "high": 30}'::jsonb, 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-04', 'Variación por calidad y tiempo', 'Porcentaje de variación aplicado por calidad del código y tiempo de resolución', '15'::jsonb, 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-05', 'Bonus/penalidad por uso de IA', 'Porcentaje de ajuste sobre la recompensa por uso de IA', '20'::jsonb, 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-08', 'XP por defecto para desbloqueo', 'Cantidad de XP requerida por defecto para desbloquear contenido', '500'::jsonb, 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-09', 'Curva de niveles', 'Escala de XP requerida para alcanzar cada nivel', '{"level_1": 0, "level_2": 1000, "level_3": 2500, "level_4": 5000, "level_5": 10000}'::jsonb, 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-10', 'Muestreo de auditoría de IA', 'Porcentaje de respuestas de IA seleccionadas para auditoría humana', '10'::jsonb, 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-11', 'Umbral anti-fuga', 'Porcentaje umbral de similitud para detección anti-fuga de soluciones', '70'::jsonb, 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-13', 'Máximo de reintentos', 'Cantidad máxima de intentos permitidos para resolver un desafío', '3'::jsonb, 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-14', 'Tolerancia de calibración', 'Margen de tolerancia aceptable en calibración de evaluadores', '{"promedio": 5, "dimension": 10}'::jsonb, 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-15', 'Recalibración periódica', 'Frecuencia o evento de recalibración de modelos evaluadores', '"mensual"'::jsonb, 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-16', 'Retención académica', 'Años de retención de registros académicos antes de archivado o anonimización', '5'::jsonb, 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-17', 'Preaviso de retención', 'Días de anticipación para notificación de políticas de retención', '90'::jsonb, 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-18', 'Mínimo de respuestas para encuesta', 'Cantidad mínima de respuestas necesarias para consolidar métricas de encuesta CSAT', '5'::jsonb, 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP)
ON CONFLICT (param_key) DO NOTHING;
