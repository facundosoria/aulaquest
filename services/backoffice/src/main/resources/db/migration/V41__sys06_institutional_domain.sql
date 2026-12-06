-- V41__sys06_institutional_domain.sql
-- Siembra SYS-06 (institutional_domain): dominio institucional para el auto-registro.
-- Valor inicial multitenant agnóstico: institucion.edu.

INSERT INTO administration.system_setting (setting_key, name, description, value, value_type, version, updated_by, updated_at)
VALUES
    ('SYS-06', 'Dominio institucional', 'Dominio de correo institucional aceptado en el auto-registro de usuarios', 'institucion.edu', 'TEXT', 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP)
ON CONFLICT (setting_key) DO NOTHING;
