-- V20261020161357: HU110 - categorias del banco de preguntas de cada profesor.
--
-- Solo agrega tablas: las preguntas que ya existen quedan sin ninguna asociacion, que es lo que
-- el banco muestra como "Sin categoria". No hay una categoria por defecto guardada.
--
-- CI-76: timestamptz para las marcas temporales. HU20: las dos tablas tienen baja logica y el
-- usuario de la app no tiene DELETE (V2 dejo los privilegios por defecto, HU20 revoco el borrado).

-- 1. Las categorias de un profesor. El nombre no se repite entre las vivas del mismo profesor sin
--    distinguir mayusculas; una categoria borrada no bloquea volver a crear el mismo nombre.
CREATE TABLE IF NOT EXISTS teoricos.item_categories (
    id          BIGSERIAL       PRIMARY KEY,
    author_id   VARCHAR(64)     NOT NULL,
    name        VARCHAR(60)     NOT NULL,
    created_at  TIMESTAMPTZ     NOT NULL,
    deleted_at  TIMESTAMPTZ,
    CONSTRAINT ck_item_categories_name_not_blank CHECK (length(btrim(name)) > 0)
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_item_categories_author_name
    ON teoricos.item_categories (author_id, lower(name))
    WHERE deleted_at IS NULL;

-- 2. En que categorias esta cada pregunta. Quitar una asociacion es una baja logica de la fila, y
--    volver a poner la misma categoria la reactiva: por eso la PK es el par y no un id propio.
CREATE TABLE IF NOT EXISTS teoricos.item_category_links (
    item_id     BIGINT          NOT NULL REFERENCES teoricos.items (id) ON DELETE RESTRICT,
    category_id BIGINT          NOT NULL REFERENCES teoricos.item_categories (id) ON DELETE RESTRICT,
    created_at  TIMESTAMPTZ     NOT NULL,
    deleted_at  TIMESTAMPTZ,
    CONSTRAINT pk_item_category_links PRIMARY KEY (item_id, category_id)
);

-- El filtro del banco por categoria busca las preguntas de una categoria; la PK ya cubre el camino
-- inverso (las categorias de cada fila del listado).
CREATE INDEX IF NOT EXISTS idx_item_category_links_category
    ON teoricos.item_category_links (category_id, item_id);
