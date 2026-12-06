-- V6: El contenido teorico compuesto por un profesor (HU14).
--
-- Un contenido es una lista ordenada de VERSIONES de item, cada una con su
-- puntaje. Se referencia item_versions y no items a proposito: editar una
-- pregunta en el banco crea una version nueva (HU10), y un contenido ya
-- compuesto tiene que seguir diciendo lo mismo que el dia que se compuso.
--
-- El id del contenido es UUID y no BIGSERIAL porque sale del servicio: viaja al
-- G09 en la ficha del desafio y despues en el vale del alumno. Un correlativo le
-- contaria a cualquiera que lo vea cuantos contenidos hay en la plataforma.
--
-- total_points y correction se guardan calculados y no se recalculan al leer:
-- son lo que el G09 ya recibio al componer (CI-73), y un contenido publicado
-- como INMEDIATA no puede pasar a DIFERIDA porque alguien edito algo despues.

CREATE TABLE IF NOT EXISTS teoricos.contents (
    id UUID PRIMARY KEY,
    author_id VARCHAR(64) NOT NULL,
    total_points INT NOT NULL,
    correction VARCHAR(16) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_contents_total_points CHECK (total_points > 0),
    CONSTRAINT ck_contents_correction CHECK (correction IN ('INMEDIATA', 'DIFERIDA'))
);

-- ON DELETE RESTRICT sobre item_versions: el banco no borra fisicamente (HU11 da
-- de baja logica), y si algun dia alguien lo intenta, una pregunta que forma
-- parte de un contenido compuesto no se va a ir en silencio.
CREATE TABLE IF NOT EXISTS teoricos.content_items (
    id BIGSERIAL PRIMARY KEY,
    content_id UUID NOT NULL REFERENCES teoricos.contents(id) ON DELETE CASCADE,
    item_version_id BIGINT NOT NULL REFERENCES teoricos.item_versions(id) ON DELETE RESTRICT,
    item_order INT NOT NULL,
    points INT NOT NULL,
    CONSTRAINT uq_content_item_order UNIQUE (content_id, item_order),
    CONSTRAINT uq_content_item_version UNIQUE (content_id, item_version_id),
    CONSTRAINT ck_content_items_order CHECK (item_order > 0),
    CONSTRAINT ck_content_items_points CHECK (points > 0)
);

CREATE INDEX IF NOT EXISTS idx_contents_author_id ON teoricos.contents(author_id);

-- No hay indice por content_id solo: uq_content_item_order ya crea uno sobre
-- (content_id, item_order), y PostgreSQL lo usa igual para buscar por la primera
-- columna. Uno aparte seria otro indice que mantener en cada escritura y ninguna
-- consulta mas rapida.
CREATE INDEX IF NOT EXISTS idx_content_items_item_version_id ON teoricos.content_items(item_version_id);
