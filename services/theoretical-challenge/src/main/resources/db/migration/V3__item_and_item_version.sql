-- V3: Tablas para el banco de preguntas versionado (HU10).
--
-- Un item representa la identidad inmutable de una pregunta (su ID nunca cambia).
-- Una item_version almacena el contenido (enunciado) en un momento dado.
-- Editar una pregunta crea una nueva version, preservando intactas las versiones
-- anteriores para no romper contenidos ya emitidos ni auditorias (CI-76).

CREATE TABLE IF NOT EXISTS teoricos.items (
    id BIGSERIAL PRIMARY KEY,
    author_id VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS teoricos.item_versions (
    id BIGSERIAL PRIMARY KEY,
    item_id BIGINT NOT NULL REFERENCES teoricos.items(id) ON DELETE RESTRICT,
    version_number INT NOT NULL,
    statement TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_item_version UNIQUE (item_id, version_number)
);

CREATE INDEX IF NOT EXISTS idx_items_author_id ON teoricos.items(author_id);
CREATE INDEX IF NOT EXISTS idx_item_versions_item_id ON teoricos.item_versions(item_id);
