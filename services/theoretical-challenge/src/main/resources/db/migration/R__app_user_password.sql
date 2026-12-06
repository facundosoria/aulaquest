-- La clave del usuario de aplicacion sigue a APP_DB_PASSWORD.
--
-- V2 crea el rol una sola vez, y Flyway nunca vuelve a correr una migracion
-- versionada: cambiar la clave en el entorno dejaba al rol con la vieja y la
-- aplicacion sin poder conectarse. Esta es repetible, y Flyway la vuelve a correr
-- cuando cambia su checksum, que se calcula con los placeholders ya reemplazados:
-- cambiar la clave la dispara en el proximo arranque, y si no cambio no hace nada.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${app_user}') THEN
        EXECUTE format('ALTER ROLE %I PASSWORD %L', '${app_user}', '${app_password}');
    END IF;
END
$$;
