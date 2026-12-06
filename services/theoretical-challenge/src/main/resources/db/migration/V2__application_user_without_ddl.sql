-- El usuario con el que se conecta la aplicacion, y todo lo que NO puede hacer.
--
-- Hasta aqui la app se conectaba con el dueno de la base: el mismo usuario con
-- el que corre Flyway. Un bug, una dependencia mal configurada o un ddl-auto
-- mal puesto alcanzaban para alterar o borrar tablas en produccion. A partir de
-- esta migracion son dos usuarios distintos:
--
--   dueno de la base  -> crea el esquema, corre las migraciones, es dueno de
--                        las tablas. Sale de FLYWAY_USER / FLYWAY_PASSWORD.
--   ${app_user}    -> SELECT/INSERT/UPDATE/DELETE sobre teoricos y nada mas.
--                        Sale de SPRING_DATASOURCE_USERNAME / _PASSWORD.
--
-- El nombre y la clave entran como placeholders de Flyway desde las mismas
-- properties que usa el datasource (ver application-prod.properties): asi la
-- migracion no puede crear un usuario distinto del que la app va a usar, y no
-- hay una sola credencial escrita en el repositorio. El checksum de Flyway se
-- calcula sobre este archivo crudo, antes de reemplazar los placeholders, asi
-- que cambiar el valor de una variable no rompe validate-on-migrate.
--
-- Rotar la clave NO se hace editando este archivo: una migracion aplicada no se
-- edita nunca. Se hace con una migracion nueva que ejecute un ALTER ROLE.

-- El IF NOT EXISTS no es decorativo: el rol vive en el cluster y no en la base,
-- asi que puede seguir existiendo despues de borrar y recrear teorico_db.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${app_user}') THEN
        EXECUTE format('CREATE ROLE %I LOGIN PASSWORD %L', '${app_user}', '${app_password}');
    END IF;
END
$$;

-- El nombre de la base no se escribe: en el compose es teoricos y en el test de
-- permisos es el que le toque al contenedor.
DO $$
BEGIN
    EXECUTE format('GRANT CONNECT ON DATABASE %I TO %I', current_database(), '${app_user}');
END
$$;

-- USAGE si, CREATE no. Este par de lineas es el que hace fallar un
-- CREATE TABLE teoricos.lo_que_sea hecho por la aplicacion: sin CREATE sobre el
-- esquema no hay forma de agregarle un objeto. ALTER y DROP no se revocan
-- porque no se otorgan: en PostgreSQL salen de ser dueno del objeto, y el dueno
-- de cada tabla es el usuario de las migraciones.
REVOKE ALL ON SCHEMA teoricos FROM "${app_user}";
GRANT USAGE ON SCHEMA teoricos TO "${app_user}";

GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA teoricos TO "${app_user}";
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA teoricos TO "${app_user}";

-- Los dos GRANT de arriba solo alcanzan a lo que existe hoy, que es nada. Estos
-- dos son los que importan: valen para las tablas que creen V3, V4... Sin esto
-- cada migracion futura tendria que acordarse de otorgar permisos, y la primera
-- que se olvide deja a la aplicacion sin poder leer su propia tabla.
-- ALTER DEFAULT PRIVILEGES aplica al rol que corre la sentencia, que es siempre
-- el de las migraciones: el mismo que despues va a crear esas tablas.
ALTER DEFAULT PRIVILEGES IN SCHEMA teoricos
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO "${app_user}";
ALTER DEFAULT PRIVILEGES IN SCHEMA teoricos
    GRANT USAGE, SELECT ON SEQUENCES TO "${app_user}";

-- El historial de migraciones queda fuera del alcance de la aplicacion, incluso
-- para leerlo: es de Flyway y de nadie mas. Va con to_regclass porque Flyway
-- crea la tabla antes de aplicar las migraciones, pero el dia que alguien
-- cambie spring.flyway.table esta migracion no tiene por que romperse.
DO $$
BEGIN
    IF to_regclass('teoricos.flyway_schema_history') IS NOT NULL THEN
        EXECUTE format('REVOKE ALL ON teoricos.flyway_schema_history FROM %I', '${app_user}');
    END IF;
END
$$;

-- Un solo esquema: una consulta sin calificar resuelve en teoricos y en ningun
-- otro lado. Hibernate ya califica todo con default_schema, esto es para lo que
-- entra por fuera de Hibernate (un psql, un script) y para que un CREATE TABLE
-- sin esquema tampoco tenga donde caer.
ALTER ROLE "${app_user}" SET search_path = teoricos;

-- Es el default desde PostgreSQL 15, pero escrito no depende de con que imagen
-- se levante la base: sin esto, public seria un esquema donde cualquier rol
-- puede crear tablas, y el usuario de aplicacion tendria su escapatoria.
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
