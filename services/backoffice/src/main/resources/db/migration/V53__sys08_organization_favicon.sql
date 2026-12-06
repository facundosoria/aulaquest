-- V53__sys08_organization_favicon.sql
-- Siembra SYS-08 (organization_favicon): favicon de la organizacion que el navegador muestra en la pestana.
--
-- Es JSON y no TEXT para que "sin favicon" viaje como null: value no admite NULL ni texto en blanco
-- (V36), pero si el texto 'null', que la API devuelve como null JSON. Un favicon se guarda como string
-- JSON con una data URL base64 de SVG, PNG, ICO o WebP de hasta 512 KiB (lo valida SystemSettingRules).
--
-- Como V36, V41 y V44: ON CONFLICT DO NOTHING, asi un favicon que un admin ya cargo no vuelve al seed.

INSERT INTO administration.system_setting (setting_key, name, description, value, value_type, version, updated_by, updated_at)
VALUES
    ('SYS-08', 'Favicon de la organizacion', 'Favicon que el navegador muestra en la pestana; null cuando no hay uno configurado', 'null', 'JSON', 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP)
ON CONFLICT (setting_key) DO NOTHING;

COMMENT ON TABLE administration.system_setting IS 'Parametros de sistema SYS-01..08 (HU19)';
