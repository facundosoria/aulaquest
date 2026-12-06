-- V20261011020628: HU84 - una pregunta generada por LLM entra una sola vez al banco.
--
-- El profesor importa desde el front las preguntas que aprobo en el generador de Tema 07, con
-- un POST /items por pregunta. Un doble clic, un reintento por un corte de red o volver a
-- apretar "Importar" no tienen que dejar la misma pregunta repetida en el banco.
--
-- 1. De que pregunta generada sale el item: el pedido de generacion y la posicion dentro del
--    borrador. No se usa el id de la pregunta porque Tema 07 le asigna uno nuevo en cada
--    version del borrador; la posicion no cambia entre versiones. Las dos columnas son
--    opcionales: los items cargados a mano y los existentes quedan sin origen.
ALTER TABLE teoricos.items ADD COLUMN IF NOT EXISTS origin_generation_request_id UUID;
ALTER TABLE teoricos.items ADD COLUMN IF NOT EXISTS origin_position INTEGER;

-- El origen va completo o no va, y la posicion empieza en 1 como en el borrador de Tema 07.
ALTER TABLE teoricos.items ADD CONSTRAINT ck_items_origin_complete
    CHECK ((origin_generation_request_id IS NULL) = (origin_position IS NULL));
ALTER TABLE teoricos.items ADD CONSTRAINT ck_items_origin_position
    CHECK (origin_position IS NULL OR origin_position >= 1);

-- 2. Un profesor no tiene dos items vivos con el mismo origen. Resuelve las dos importaciones
--    simultaneas: la segunda choca con el indice y el servicio devuelve el item de la primera.
--    Solo mira los items no borrados, para que el profesor pueda volver a importar una
--    pregunta que borro, y solo los que tienen origen, que son pocos frente a todo el banco.
CREATE UNIQUE INDEX IF NOT EXISTS ux_items_author_origin
    ON teoricos.items (author_id, origin_generation_request_id, origin_position)
    WHERE deleted_at IS NULL AND origin_generation_request_id IS NOT NULL;
