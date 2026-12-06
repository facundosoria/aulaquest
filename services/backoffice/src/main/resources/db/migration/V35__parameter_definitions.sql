-- ============================================================================
-- V35__parameter_definitions.sql
-- Catálogo dinámico de parámetros (Metadata), clasificación COURSE / SYSTEM y
-- alineación con el modelo híbrido acordado con Tema 02 (Cursos).
--
-- Tarea: Sprint 3 / S3-01 (Damián Gabriel equipo)
-- Referencias:
--   - acuerdo-integracion-t02-cursos-parametros.md v2 (modelo híbrido)
--   - propuesta-motor-dinamico-parametros.md
-- ============================================================================

-- 1. Catálogo maestro de definiciones de parámetros (Metadata)
CREATE TABLE IF NOT EXISTS administration.parameter_definition (
    param_key VARCHAR(50) PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    description TEXT,
    owner_microservice VARCHAR(50) NOT NULL,
    parameter_type VARCHAR(20) NOT NULL CHECK (parameter_type IN ('COURSE', 'SYSTEM')),
    value_type VARCHAR(20) NOT NULL CHECK (value_type IN ('INTEGER', 'DECIMAL', 'BOOLEAN', 'STRING', 'OBJECT', 'ARRAY')),
    validation_rules JSONB,
    default_value JSONB NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'DEPRECATED')),
    created_at TIMESTAMP WITHOUT TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    created_by VARCHAR(100) NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_param_def_owner ON administration.parameter_definition(owner_microservice);
CREATE INDEX IF NOT EXISTS idx_param_def_type ON administration.parameter_definition(parameter_type);

-- 2. Incorporar columna parameter_type en administration.global_parameter
ALTER TABLE administration.global_parameter
    ADD COLUMN IF NOT EXISTS parameter_type VARCHAR(20) NOT NULL DEFAULT 'SYSTEM' CHECK (parameter_type IN ('COURSE', 'SYSTEM'));

-- 3. Backfill de PAR-01..24 en administration.parameter_definition
INSERT INTO administration.parameter_definition (
    param_key, name, description, owner_microservice, parameter_type, value_type, validation_rules, default_value, status, created_by, created_at
)
VALUES
    -- ==========================================
    -- Parámetros de Curso (COURSE)
    -- ==========================================
    ('PAR-01', 'XP base por dificultad', 'XP base según dificultad (fácil, medio, difícil)',
     'T03_CHALLENGES', 'COURSE', 'OBJECT',
     '{"type": "object", "rule": "difficulty_xp"}'::jsonb,
     '{"easy": 100, "medium": 250, "hard": 500}'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-02', 'XP de desafíos personalizados', 'XP otorgada por desafíos personalizados según complejidad',
     'T03_CHALLENGES', 'COURSE', 'OBJECT',
     '{"type": "object", "rule": "difficulty_xp"}'::jsonb,
     '{"low": 10, "medium": 20, "high": 30}'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-03', 'Monedas por desafío', 'Monedas otorgadas por desafío obligatorio/opcional',
     'T03_CHALLENGES', 'COURSE', 'OBJECT',
     '{"type": "object", "rule": "catalog_amount"}'::jsonb,
     '{"mandatory": 100, "optional": 50}'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-04', 'Variación por calidad y tiempo', 'Porcentaje de variación aplicado por calidad del código y tiempo de resolución',
     'T03_CHALLENGES', 'COURSE', 'INTEGER',
     '{"min": 0, "max": 100}'::jsonb,
     '15'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-05', 'Bonus/penalidad por uso de IA', 'Porcentaje de ajuste sobre la recompensa por uso de IA',
     'T03_CHALLENGES', 'COURSE', 'INTEGER',
     '{"min": 0, "max": 100}'::jsonb,
     '20'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-08', 'XP por defecto para desbloqueo', 'Cantidad de XP requerida por defecto para desbloquear contenido',
     'T10_ROADMAP', 'COURSE', 'INTEGER',
     '{"min": 1, "max": 2147483647}'::jsonb,
     '500'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-09', 'Curva de niveles', 'Escala de XP requerida para alcanzar cada nivel (curva PRD)',
     'T10_ROADMAP', 'COURSE', 'OBJECT',
     '{"type": "object", "rule": "level_curve"}'::jsonb,
     '{"level_1": 0, "level_2": 250, "level_3": 600, "level_4": 1100, "level_5": 1800, "level_6": 2800, "level_7": 4200, "level_8": 6000, "level_9": 8500, "level_10": 12000}'::jsonb,
     'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-12', 'Vidas iniciales y máximo', 'Vidas iniciales y máximo del tanque',
     'T08_BANK', 'COURSE', 'OBJECT',
     '{"type": "object", "rule": "lives"}'::jsonb,
     '{"initial_lives": 3, "max_lives": 3}'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-13', 'Máximo de reintentos', 'Cantidad máxima de intentos permitidos para resolver un desafío',
     'T03_CHALLENGES', 'COURSE', 'INTEGER',
     '{"min": 1, "max": 2147483647}'::jsonb,
     '3'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-19', 'Penalidad por entrega tardía', 'Porcentaje de penalidad aplicado a la recompensa por entrega tardía',
     'T05_PRACTICES', 'COURSE', 'INTEGER',
     '{"min": 0, "max": 100}'::jsonb,
     '30'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-20', 'Ventana de gracia para entrega tardía', 'Horas disponibles para realizar una entrega tardía con penalidad',
     'T05_PRACTICES', 'COURSE', 'INTEGER',
     '{"min": 1, "max": 168}'::jsonb,
     '48'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    -- ==========================================
    -- Parámetros de Sistema (SYSTEM)
    -- ==========================================
    ('PAR-06', 'Precio de una vida', 'Precio en monedas de una vida',
     'T09_MARKET', 'SYSTEM', 'INTEGER',
     '{"min": 1, "max": 2147483647}'::jsonb,
     '300'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-07', 'Precio de equipamiento', 'Precios cosméticos del catálogo',
     'T09_MARKET', 'SYSTEM', 'OBJECT',
     '{"type": "object", "rule": "catalog_amount"}'::jsonb,
     '{"avatarBorder": 150, "badgeGlow": 300, "titleColor": 500}'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-10', 'Muestreo de auditoría de IA', 'Porcentaje de respuestas de IA seleccionadas para auditoría humana',
     'T07_LLM', 'SYSTEM', 'INTEGER',
     '{"min": 0, "max": 100}'::jsonb,
     '10'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-11', 'Umbral anti-fuga', 'Porcentaje umbral de similitud para detección anti-fuga de soluciones',
     'T03_CHALLENGES', 'SYSTEM', 'INTEGER',
     '{"min": 0, "max": 100}'::jsonb,
     '70'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-14', 'Tolerancia de calibración', 'Margen de tolerancia aceptable en calibración de evaluadores',
     'T07_LLM', 'SYSTEM', 'OBJECT',
     '{"type": "object", "rule": "tolerance"}'::jsonb,
     '{"average": 5, "dimension": 10}'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-15', 'Recalibración periódica', 'Frecuencia o evento de recalibración de modelos evaluadores',
     'T07_LLM', 'SYSTEM', 'STRING',
     '{"type": "string", "min_length": 1}'::jsonb,
     '"mensual"'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-16', 'Retención académica', 'Años de retención de registros académicos antes de archivado o anonimización',
     'T01_USERS', 'SYSTEM', 'INTEGER',
     '{"min": 1, "max": 2147483647}'::jsonb,
     '5'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-17', 'Preaviso de retención', 'Días de anticipación para notificación de políticas de retención',
     'T01_USERS', 'SYSTEM', 'INTEGER',
     '{"min": 1, "max": 2147483647}'::jsonb,
     '90'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-18', 'Mínimo de respuestas para encuesta', 'Cantidad mínima de respuestas necesarias para consolidar métricas de encuesta CSAT',
     'T02_COURSES', 'SYSTEM', 'INTEGER',
     '{"min": 1, "max": 2147483647}'::jsonb,
     '5'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-22', 'Límite de desafíos personalizados IA', 'Cantidad máxima diaria de desafíos personalizados generados por IA por alumno',
     'T07_LLM', 'SYSTEM', 'INTEGER',
     '{"min": 1, "max": 20}'::jsonb,
     '3'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-23', 'Frescura máxima de lectura en analítica', 'Minutos máximos permitidos sin recibir eventos de un microservicio antes de alertar desactualización',
     'T12_BACKOFFICE', 'SYSTEM', 'INTEGER',
     '{"min": 1, "max": 120}'::jsonb,
     '15'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-24', 'Timeout de sesión', 'Minutos de inactividad para cerrar la sesión',
     'T01_USERS', 'SYSTEM', 'INTEGER',
     '{"min": 1, "max": 2147483647}'::jsonb,
     '30'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP),

    ('PAR-26', 'Dominios de mail institucional', 'Dominios de mail institucional aceptados en el auto-registro de usuarios',
     'T01_USERS', 'SYSTEM', 'ARRAY',
     '{"type": "array", "min_items": 1, "rule": "email_domains"}'::jsonb,
     '["frc.utn.edu.ar"]'::jsonb, 'ACTIVE', 'SYSTEM_SEED', CURRENT_TIMESTAMP)
ON CONFLICT (param_key) DO UPDATE SET
    parameter_type = EXCLUDED.parameter_type,
    owner_microservice = EXCLUDED.owner_microservice,
    validation_rules = EXCLUDED.validation_rules,
    value_type = EXCLUDED.value_type;

-- 4. Actualizar parameter_type en administration.global_parameter según la clasificación oficial
UPDATE administration.global_parameter
SET parameter_type = 'COURSE'
WHERE param_key IN (
    'PAR-01', 'PAR-02', 'PAR-03', 'PAR-04', 'PAR-05',
    'PAR-08', 'PAR-09', 'PAR-12', 'PAR-13', 'PAR-19', 'PAR-20'
);

UPDATE administration.global_parameter
SET parameter_type = 'SYSTEM'
WHERE param_key IN (
    'PAR-06', 'PAR-07', 'PAR-10', 'PAR-11', 'PAR-14',
    'PAR-15', 'PAR-16', 'PAR-17', 'PAR-18', 'PAR-22',
    'PAR-23', 'PAR-24', 'PAR-26'
);

