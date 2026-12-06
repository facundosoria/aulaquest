-- V20261009173347: HU74 - modo de presentacion, navegacion y forma del nivel del contenido.
--
-- Reemplaza a V20261007121136, que nunca llego a develop: como el archivo viejo solo existia en
-- esta rama, se reescribe en vez de sumar otra migracion encima. Las tres columnas son datos que
-- elige el profesor al componer; ninguna cambia la nota ni lo que ve el motor.
--
-- Todas son tablas de referencia y no CHECK, para que sumar un valor sea un INSERT (ver
-- V20260924120000). Los DEFAULT dejan a los contenidos ya compuestos como los venian viendo los
-- alumnos: clasicos, de navegacion libre y con la pasarela.

-- 1) presentation_mode: como ve el alumno el contenido.
CREATE TABLE IF NOT EXISTS teoricos.presentation_modes (
    code VARCHAR(16) PRIMARY KEY
);

INSERT INTO teoricos.presentation_modes (code) VALUES
    ('CLASSIC'),
    ('ARCADE')
ON CONFLICT (code) DO NOTHING;

ALTER TABLE teoricos.contents
    ADD COLUMN IF NOT EXISTS presentation_mode VARCHAR(16) NOT NULL DEFAULT 'CLASSIC';

ALTER TABLE teoricos.contents
    ADD CONSTRAINT fk_contents_presentation_mode
        FOREIGN KEY (presentation_mode) REFERENCES teoricos.presentation_modes (code);

-- 2) navigation: si el alumno puede volver sobre sus respuestas (FREE) o solo avanzar
--    (FORWARD_ONLY). La regla la hace cumplir el back al guardar el borrador.
CREATE TABLE IF NOT EXISTS teoricos.navigation_modes (
    code VARCHAR(16) PRIMARY KEY
);

INSERT INTO teoricos.navigation_modes (code) VALUES
    ('FREE'),
    ('FORWARD_ONLY')
ON CONFLICT (code) DO NOTHING;

ALTER TABLE teoricos.contents
    ADD COLUMN IF NOT EXISTS navigation VARCHAR(16) NOT NULL DEFAULT 'FREE';

ALTER TABLE teoricos.contents
    ADD CONSTRAINT fk_contents_navigation
        FOREIGN KEY (navigation) REFERENCES teoricos.navigation_modes (code);

-- 3) level_kind: la forma del nivel del arcade. El back solo la guarda y la devuelve.
CREATE TABLE IF NOT EXISTS teoricos.level_kinds (
    code VARCHAR(16) PRIMARY KEY
);

INSERT INTO teoricos.level_kinds (code) VALUES
    ('WALKWAY'),
    ('TOWER')
ON CONFLICT (code) DO NOTHING;

ALTER TABLE teoricos.contents
    ADD COLUMN IF NOT EXISTS level_kind VARCHAR(16) NOT NULL DEFAULT 'WALKWAY';

ALTER TABLE teoricos.contents
    ADD CONSTRAINT fk_contents_level_kind
        FOREIGN KEY (level_kind) REFERENCES teoricos.level_kinds (code);
