-- V20261002154500: HU20 - Revocar DELETE y TRUNCATE al usuario de la aplicacion (CA2, D10).
--
-- Para garantizar que no existan borrados fisicos ni siquiera por consultas directas
-- del usuario de aplicacion, se revocan los privilegios DELETE y TRUNCATE sobre todas
-- las tablas del esquema teoricos, tanto existentes como futuras.

REVOKE DELETE, TRUNCATE ON ALL TABLES IN SCHEMA teoricos FROM "${app_user}";

ALTER DEFAULT PRIVILEGES IN SCHEMA teoricos
    REVOKE DELETE, TRUNCATE ON TABLES FROM "${app_user}";
