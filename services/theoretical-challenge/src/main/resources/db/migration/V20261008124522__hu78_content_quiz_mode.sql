-- V20261008124522: Modo del cuestionario (HU78, cuestionario del mago).
--
-- El profesor elige al componer si el contenido es un cuestionario comun
-- (STANDARD) o del mago (WIZARD), que se resuelve pregunta por pregunta con una
-- ruleta de hechizos. El modo se fija al componer y no cambia despues.
--
-- Tabla de referencia y no un CHECK, como item_types (V20260924120000): sumar un
-- modo mas adelante es un INSERT aditivo y no obliga a reescribir la lista
-- entera (CONTRIBUTING.md, seccion 8). Los permisos del usuario de aplicacion
-- salen de ALTER DEFAULT PRIVILEGES (V2).
--
-- NOT NULL con DEFAULT 'STANDARD': los contenidos compuestos antes de esta
-- migracion son cuestionarios comunes, y una composicion que no envia el modo
-- tambien. El contrato con el motor no cambia.

CREATE TABLE IF NOT EXISTS teoricos.quiz_modes (
    code VARCHAR(16) PRIMARY KEY
);

INSERT INTO teoricos.quiz_modes (code) VALUES
    ('STANDARD'),
    ('WIZARD')
ON CONFLICT (code) DO NOTHING;

ALTER TABLE teoricos.contents
    ADD COLUMN IF NOT EXISTS quiz_mode VARCHAR(16) NOT NULL DEFAULT 'STANDARD';

ALTER TABLE teoricos.contents
    ADD CONSTRAINT fk_contents_quiz_mode
        FOREIGN KEY (quiz_mode) REFERENCES teoricos.quiz_modes (code);
