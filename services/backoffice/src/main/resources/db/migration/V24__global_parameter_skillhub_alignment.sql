-- V24__global_parameter_skillhub_alignment.sql
-- Alinea el seed de parámetros con los contratos publicados en Skill Hub.
-- Tarea: P-12 / 07-T1 (equipo) ·  alineado con autorización.
-- Referencia: backoffice-global-parameters-contract v1 · backoffice-t07-evaluacion-llm-contract v1
--             backoffice-t08-banco-contract v1 (owning_team: Backoffice Tema 12).

-- 1) PAR-14: clave promedio -> average (Skill Hub backoffice-t07-evaluacion-llm-contract v1)
-- Conserva los números vigentes (un admin pudo haberlos cambiado desde el panel) y deja una versión
-- nueva con su fila de historial, como V31 y V32. Si PAR-14 ya no tiene la clave "promedio", no toca nada.
WITH renamed AS (
    UPDATE administration.global_parameter
    SET value = (value - 'promedio') || jsonb_build_object('average', value -> 'promedio'),
        version = version + 1,
        updated_by = 'SYSTEM_ALIGN',
        updated_at = CURRENT_TIMESTAMP
    WHERE param_key = 'PAR-14'
      AND value ? 'promedio'
    RETURNING param_key, value, version, updated_by, updated_at
)
INSERT INTO administration.global_parameter_history (param_key, value, version, reason, updated_by, updated_at)
SELECT param_key, value, version, 'PAR-14 average key (Skill Hub)', updated_by, updated_at
FROM renamed;

-- 2) Sembrar PAR-03/06/07/12/24 (todos son del Backoffice según Skill Hub; antes figuraban EXTERNOS)
INSERT INTO administration.global_parameter (param_key, name, description, value, version, status, value_type, consumers, updated_by, updated_at)
VALUES
    ('PAR-03', 'Monedas por desafío', 'Monedas otorgadas por desafío obligatorio/opcional', '{"mandatory": 100, "optional": 50}'::jsonb, 1, 'CONFIRMED', 'OBJECT', 'T03, T09', 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-06', 'Precio de una vida', 'Precio en monedas de una vida', '300'::jsonb, 1, 'CONFIRMED', 'INTEGER', 'T09', 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-07', 'Precio de equipamiento', 'Precios cosméticos del catálogo', '{"avatarBorder": 150, "badgeGlow": 300, "titleColor": 500}'::jsonb, 1, 'CONFIRMED', 'OBJECT', 'T09', 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-12', 'Vidas iniciales y máximo', 'Vidas iniciales y máximo del tanque', '{"initialLives": 3, "maxLives": 3}'::jsonb, 1, 'CONFIRMED', 'OBJECT', 'T08', 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('PAR-24', 'Timeout de sesión', 'Minutos de inactividad para cerrar la sesión', '30'::jsonb, 1, 'CONFIRMED', 'INTEGER', 'T01', 'SYSTEM_SEED', CURRENT_TIMESTAMP)
ON CONFLICT (param_key) DO NOTHING;

-- 3) Historial v1 de los nuevos
INSERT INTO administration.global_parameter_history (param_key, value, version, reason, updated_by, updated_at)
SELECT param_key, value, version, 'SYSTEM_SEED', updated_by, updated_at
FROM administration.global_parameter
WHERE param_key IN ('PAR-03', 'PAR-06', 'PAR-07', 'PAR-12', 'PAR-24');

-- 4) PAR-22: CANDIDATE -> CONFIRMED (valor 3/día ratificado por Skill Hub)
UPDATE administration.global_parameter
SET status = 'CONFIRMED', updated_by = 'SYSTEM_ALIGN', updated_at = CURRENT_TIMESTAMP
WHERE param_key = 'PAR-22';

-- 5) PAR-08: consumidor correcto T10 (Skill Hub); antes figuraba T02
UPDATE administration.global_parameter
SET consumers = 'T10', updated_by = 'SYSTEM_ALIGN', updated_at = CURRENT_TIMESTAMP
WHERE param_key = 'PAR-08';
