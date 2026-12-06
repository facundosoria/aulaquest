-- HU50 - Copia de los items fijos al componer (CI-72, D1).
--
-- Al componer, cada pregunta fija se copia y el contenido apunta a la copia. La
-- copia es un item mas de la tabla items, del mismo profesor, con su propia
-- version 1: asi editarla (HU48) sigue el mismo versionado del banco (HU10) y no
-- toca ni la pregunta original ni la copia de otro contenido.
--
-- Una copia se distingue de una pregunta del banco solo por estas dos columnas:
--   source_item_id         la pregunta del banco de la que salio. Si se compone
--                          a partir de otra copia, sigue siendo la del banco: la
--                          vista del banco cuenta los usos de su pregunta.
--   source_item_version_id la version exacta cuyo enunciado, payload y clave se
--                          copiaron.
-- En el banco las dos son NULL; en una copia, las dos tienen valor.
--
-- Los contenidos compuestos antes de esta migracion no se convierten: siguen
-- apuntando a la version del banco. Reapuntarlos cambiaria el itemVersionId de
-- borradores, evaluaciones y sorteos de calculadas que ya lo guardaron.

ALTER TABLE teoricos.items
    ADD COLUMN IF NOT EXISTS source_item_id BIGINT;

ALTER TABLE teoricos.items
    ADD COLUMN IF NOT EXISTS source_item_version_id BIGINT;

ALTER TABLE teoricos.items
    ADD CONSTRAINT fk_items_source_item
        FOREIGN KEY (source_item_id) REFERENCES teoricos.items (id) ON DELETE RESTRICT;

ALTER TABLE teoricos.items
    ADD CONSTRAINT fk_items_source_item_version
        FOREIGN KEY (source_item_version_id) REFERENCES teoricos.item_versions (id) ON DELETE RESTRICT;

-- Datos obligatorios de la copia (HU50): el origen y la version copiada van
-- juntos. Una sin la otra no es ni banco ni copia.
ALTER TABLE teoricos.items
    ADD CONSTRAINT ck_items_source_complete
        CHECK ((source_item_id IS NULL) = (source_item_version_id IS NULL));

-- "Usada en N cuestionarios": se buscan las copias de cada pregunta del banco.
CREATE INDEX IF NOT EXISTS idx_items_source_item_id ON teoricos.items (source_item_id);

-- "Mi banco" lista solo las preguntas originales del profesor.
CREATE INDEX IF NOT EXISTS idx_items_bank_author_id ON teoricos.items (author_id)
    WHERE source_item_id IS NULL;
