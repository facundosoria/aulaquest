-- V20260924120000: Tabla de referencia para los tipos de pregunta, en vez de
-- reescribir el CHECK entero (deuda de V11 y V14).
--
-- V11 (HU12) y V14 (HU37) agregaron tipos nuevos reescribiendo
-- ck_item_versions_type completo: DROP CONSTRAINT + ADD CONSTRAINT con la
-- lista de los 8 valores. Postgres no tiene un ALTER CHECK que agregue un
-- valor solo, asi que cada tipo nuevo obliga a conocer y repetir la lista
-- entera. Con varias ramas sumando tipos en paralelo (HU38, HU42, HU43,
-- HU44), la migracion que se mergea segunda reescribe el CHECK sin conocer
-- el tipo que agrego la primera y lo pisa en silencio: no es un conflicto
-- de git, es una migracion que aplica sin error y deja una columna que
-- antes aceptaba un valor y ahora lo rechaza.
--
-- Se reemplaza el CHECK por una tabla de referencia: sumar un tipo pasa a
-- ser un INSERT aditivo en la migracion de esa HU, nunca pisa lo que
-- agrego otro grupo, y no hace falta conocer la lista historica completa
-- para escribirlo. Los permisos del usuario de aplicacion sobre esta tabla
-- salen solos de ALTER DEFAULT PRIVILEGES (V2), como para cualquier otra
-- tabla nueva.
--
-- De aca en mas, las migraciones se versionan por timestamp
-- (V<yyyyMMddHHmmss>__...) y no secuencial: elimina la pelea por "quien es
-- la proxima V" entre ramas que no se ven entre si. Flyway ordena por el
-- valor numerico de la version, asi que este archivo convive sin problema
-- con las V1..V14 existentes (ver CONTRIBUTING.md, seccion 8).

CREATE TABLE IF NOT EXISTS teoricos.item_types (
    code VARCHAR(20) PRIMARY KEY
);

INSERT INTO teoricos.item_types (code) VALUES
    ('MULTIPLE_CHOICE'),
    ('TRUE_FALSE'),
    ('MATCHING'),
    ('ORDERING'),
    ('SHORT_ANSWER'),
    ('NUMERIC'),
    ('MISSING_WORD'),
    ('RANDOM_MATCHING')
ON CONFLICT (code) DO NOTHING;

ALTER TABLE teoricos.item_versions
    DROP CONSTRAINT ck_item_versions_type;

ALTER TABLE teoricos.item_versions
    ADD CONSTRAINT fk_item_versions_type
        FOREIGN KEY (type) REFERENCES teoricos.item_types (code);
