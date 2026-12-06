-- V4: Logical deletion of bank items (HU11).
--
-- Adds the deletion mark to the items table created in V3. The column is null while
-- the item is active; a logical deletion sets the instant so the item leaves the
-- listing, but the row and its versions stay because a delivered content may still
-- reference them. There is never a physical delete (CI-76: timestamptz).

ALTER TABLE teoricos.items ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;

-- Indice parcial: la unica consulta que usa la columna es el listado
-- "author_id = ? AND deleted_at IS NULL". Un indice sobre deleted_at sola tendria
-- selectividad muy baja (la columna es casi siempre null); este cubre esa consulta.
CREATE INDEX IF NOT EXISTS idx_items_active_by_author
    ON teoricos.items(author_id) WHERE deleted_at IS NULL;
