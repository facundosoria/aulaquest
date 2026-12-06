-- V36__system_parameters_catalog.sql
-- Catalogo de parametros de sistema SYS-01..05 (HU19, tarea S3-09) · equipo.
-- No son parametros PAR: no los consume otro tema, no viajan por administration.events y no
-- entran en parameter_definition (V35). Los lee el front y el motor de reportes (SYS-05).
--
-- value es TEXT y no VARCHAR(255): SYS-05 guarda un JSON que puede crecer. La forma de cada
-- valor la valida la API por clave (SystemSettingRules); value_type solo dice como devolverlo:
-- TEXT viaja como string y JSON como objeto.
--
-- Como V34: ON CONFLICT DO NOTHING, asi un valor que un admin ya cambio no vuelve al seed.

CREATE TABLE IF NOT EXISTS administration.system_setting (
    setting_key VARCHAR(10)  NOT NULL,
    name        VARCHAR(100) NOT NULL,
    description TEXT,
    value       TEXT         NOT NULL,
    value_type  VARCHAR(10)  NOT NULL,
    version     INTEGER      NOT NULL DEFAULT 1,
    updated_by  VARCHAR(100),
    updated_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_system_setting PRIMARY KEY (setting_key),
    CONSTRAINT ck_system_setting_key CHECK (setting_key ~ '^SYS-[0-9]{2}$'),
    CONSTRAINT ck_system_setting_value_type CHECK (value_type IN ('TEXT', 'JSON')),
    CONSTRAINT ck_system_setting_value_not_blank CHECK (btrim(value) <> ''),
    CONSTRAINT ck_system_setting_version CHECK (version >= 1)
);

COMMENT ON TABLE administration.system_setting IS 'Parametros de sistema SYS-01..05 (HU19)';
COMMENT ON COLUMN administration.system_setting.value IS 'Valor actual; JSON en texto cuando value_type = JSON';

INSERT INTO administration.system_setting (setting_key, name, description, value, value_type, version, updated_by, updated_at)
VALUES
    ('SYS-01', 'Idioma predeterminado', 'Idioma de la plataforma: es o en', 'es', 'TEXT', 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('SYS-02', 'Zona horaria oficial', 'Zona horaria IANA en la que se muestran las fechas', 'America/Argentina/Cordoba', 'TEXT', 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('SYS-03', 'Formato de fecha y hora', 'Patron con el que se muestran las fechas y horas', 'dd/MM/yyyy HH:mm', 'TEXT', 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('SYS-04', 'Locale numerico', 'Locale con el que se formatean los numeros', 'es-AR', 'TEXT', 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP),
    ('SYS-05', 'Limites de los reportes', 'Dias minimos, por defecto y maximos del periodo de un reporte', '{"min_days": 7, "default_days": 30, "max_days": 180}', 'JSON', 1, 'SYSTEM_SEED', CURRENT_TIMESTAMP)
ON CONFLICT (setting_key) DO NOTHING;
