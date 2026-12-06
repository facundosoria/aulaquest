-- V7: Los cuatro tipos autocorregibles con su clave (HU12).
--
-- Agrega a item_versions lo que HU10 dejo afuera a proposito: el tipo de
-- pregunta y su payload/criterion. Van en la version y no en el item, porque
-- cambiar el tipo o la clave de una pregunta es una edicion como cualquier
-- otra: crea una version nueva sin tocar las anteriores.
--
-- El tipo es un enum acotado (mismo patron que el CHECK de correction en V6);
-- payload y criterion son jsonb porque su forma cambia segun el tipo, y
-- validarla es responsabilidad del servicio, no de la base.
--
-- Las tres columnas son NOT NULL sin default: HU12 todavia no tiene ningun
-- profesor de verdad cargando preguntas, asi que no hay filas existentes que
-- backfillear. Si eso deja de ser cierto, esta migracion deja de aplicar tal
-- cual y hace falta una que rellene antes de exigir NOT NULL.

ALTER TABLE teoricos.item_versions
    ADD COLUMN IF NOT EXISTS type VARCHAR(20) NOT NULL,
    ADD COLUMN IF NOT EXISTS payload JSONB NOT NULL,
    ADD COLUMN IF NOT EXISTS criterion JSONB NOT NULL;

ALTER TABLE teoricos.item_versions
    ADD CONSTRAINT ck_item_versions_type
        CHECK (type IN ('MULTIPLE_CHOICE', 'TRUE_FALSE', 'MATCHING', 'ORDERING'));
