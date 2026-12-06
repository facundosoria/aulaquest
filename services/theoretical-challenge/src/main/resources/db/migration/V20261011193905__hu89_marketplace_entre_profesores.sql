-- V20261011193905: HU89 - marketplace de contenidos teoricos y de preguntas entre profesores.
--
-- Dos mitades:
--   1. El motor (G09-HU46) publica desafios y orquesta la copia. Teoricos duplica el contenido
--      del desafio copiado, una sola vez por desafio destino aunque el motor reintente.
--   2. Teoricos publica las preguntas del banco que el profesor elige compartir y deja que otro
--      profesor las copie a su propio banco.
--
-- CI-76: timestamptz para las marcas temporales.

-- 1. Una fila por copia confirmada de contenido. El desafio destino es la identidad estable que
--    elige el motor: si vuelve a pedir la misma copia (respuesta perdida, worker de recuperacion),
--    se responde con esta fila en lugar de duplicar. Se guarda lo que se pidio para distinguir un
--    reintento de un pedido distinto sobre el mismo destino, y para responder aunque el origen se
--    haya editado o retirado despues.
CREATE TABLE IF NOT EXISTS teoricos.content_copies (
    new_challenge_id    UUID            PRIMARY KEY,
    source_challenge_id UUID            NOT NULL,
    source_content_id   UUID            NOT NULL REFERENCES teoricos.contents (id) ON DELETE RESTRICT,
    source_revision     VARCHAR(100)    NOT NULL,
    target_professor_id VARCHAR(64)     NOT NULL,
    content_id          UUID            NOT NULL REFERENCES teoricos.contents (id) ON DELETE RESTRICT,
    created_at          TIMESTAMPTZ     NOT NULL,
    deleted_at          TIMESTAMPTZ,
    CONSTRAINT uq_content_copies_content UNIQUE (content_id)
);

-- 2. La publicacion de una pregunta del banco. Va completa o no va, y nunca en una copia de un
--    contenido (HU50): esas no estan en el banco de nadie.
ALTER TABLE teoricos.items ADD COLUMN IF NOT EXISTS sharing_id UUID;
ALTER TABLE teoricos.items ADD COLUMN IF NOT EXISTS shared_at TIMESTAMPTZ;

ALTER TABLE teoricos.items ADD CONSTRAINT ck_items_sharing_complete
    CHECK ((sharing_id IS NULL) = (shared_at IS NULL));
ALTER TABLE teoricos.items ADD CONSTRAINT ck_items_sharing_bank_only
    CHECK (sharing_id IS NULL OR source_item_id IS NULL);

-- El catalogo lista solo las publicaciones activas, de la mas nueva a la mas vieja.
CREATE INDEX IF NOT EXISTS idx_items_active_sharing
    ON teoricos.items (shared_at DESC, id DESC)
    WHERE sharing_id IS NOT NULL AND deleted_at IS NULL;

-- 3. De que pregunta publicada salio una pregunta copiada desde el catalogo. No se usan las
--    columnas de HU50 (source_item_id): esas marcan una copia de contenido, que no esta en el
--    banco, y la pregunta copiada desde el catalogo si es del banco de quien la copia.
ALTER TABLE teoricos.items ADD COLUMN IF NOT EXISTS marketplace_source_item_id BIGINT;
ALTER TABLE teoricos.items ADD COLUMN IF NOT EXISTS marketplace_source_version_id BIGINT;

ALTER TABLE teoricos.items ADD CONSTRAINT fk_items_marketplace_source_item
    FOREIGN KEY (marketplace_source_item_id) REFERENCES teoricos.items (id) ON DELETE RESTRICT;
ALTER TABLE teoricos.items ADD CONSTRAINT fk_items_marketplace_source_version
    FOREIGN KEY (marketplace_source_version_id) REFERENCES teoricos.item_versions (id) ON DELETE RESTRICT;
ALTER TABLE teoricos.items ADD CONSTRAINT ck_items_marketplace_source_complete
    CHECK ((marketplace_source_item_id IS NULL) = (marketplace_source_version_id IS NULL));

-- Un doble clic en "Copiar" no deja la misma pregunta dos veces en el banco: la segunda copia
-- choca con el indice y el servicio devuelve la primera. Solo entre las vivas, para que el
-- profesor pueda volver a copiar una pregunta que borro.
CREATE UNIQUE INDEX IF NOT EXISTS ux_items_author_marketplace_source
    ON teoricos.items (author_id, marketplace_source_version_id)
    WHERE deleted_at IS NULL AND marketplace_source_version_id IS NOT NULL;
