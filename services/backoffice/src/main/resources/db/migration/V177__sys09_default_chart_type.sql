-- V177: Seed SYS-09 (default chart type) into administration.system_setting.
-- Defines the initial visualization type for accessible charts across the platform:
-- donut, bar, bar-horizontal or table.

INSERT INTO administration.system_setting
    (setting_key, name, description, value, value_type, version, updated_by)
VALUES (
    'SYS-09',
    'Tipo de gráfico predeterminado',
    'Tipo de visualización inicial para los gráficos accesibles de la plataforma: donut, bar, bar-horizontal o table',
    'donut',
    'TEXT',
    1,
    'SYSTEM_SEED'
)
ON CONFLICT (setting_key) DO NOTHING;

COMMENT ON TABLE administration.system_setting IS
    'Parametros de sistema SYS-01..09 (HU19)';
