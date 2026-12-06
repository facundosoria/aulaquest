-- V44__sys07_organization_logo.sql
-- Siembra SYS-07 (organization_logo): logotipo de la organizacion que el front muestra en el shell.
--
-- Es JSON y no TEXT para que "sin logo" viaje como null: value no admite NULL ni texto en blanco
-- (V36), pero si el texto 'null', que la API devuelve como null JSON. Un logo se guarda como string
-- JSON con una data URL base64 de SVG, PNG o WebP de hasta 512 KiB (lo valida SystemSettingRules).
--
-- Como V36 y V41: ON CONFLICT DO NOTHING, asi un logo que un admin ya cargo no vuelve al seed.

INSERT INTO administration.system_setting (setting_key, name, description, value, value_type, version, updated_by, updated_at)
VALUES
    ('SYS-07', 'Logotipo de la organizacion', 'Logotipo que el front muestra en el shell; null cuando no hay uno configurado', 'null', 'JSON', 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP)
ON CONFLICT (setting_key) DO NOTHING;

COMMENT ON TABLE administration.system_setting IS 'Parametros de sistema SYS-01..07 (HU19)';
