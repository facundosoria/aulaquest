-- V20261024185014: HU108 (#8212) - De donde vino una pregunta importada: el generador de Tema 07 o un archivo.
--
-- HU84 guarda el origin de una pregunta del generador (pedido de generacion y posicion) y el spike HU93 reuso
-- esas columnas para no importar dos veces la fila de un archivo, con un "pedido" calculado del contenido. Sin
-- distinguirlos, GET /items/{id} presenta una pregunta del archivo como generada por IA, y HU91 le pide a Tema 07
-- la sugerencia de correccion de un pedido que no existe: desde HU111 la pregunta tiene cohorte de curso, que es
-- lo que HU91 usaba para decidir que venia del generador.
--
-- Los valores van en una tabla de referencia y no en un CHECK (CONTRIBUTING §8): sumar un origen es un INSERT.
-- Los permisos del usuario de aplicacion salen de ALTER DEFAULT PRIVILEGES (V2).

CREATE TABLE IF NOT EXISTS teoricos.item_origin_source (
    code VARCHAR(20) PRIMARY KEY
);

INSERT INTO teoricos.item_origin_source (code) VALUES
    ('GENERATOR'),
    ('FILE')
ON CONFLICT (code) DO NOTHING;

ALTER TABLE teoricos.items
    ADD COLUMN origin_source VARCHAR(20)
        CONSTRAINT fk_items_origin_source REFERENCES teoricos.item_origin_source (code);

-- Las preguntas que ya tienen origin. El pedido de un archivo es un UUID de version 3 (UUID.nameUUIDFromBytes,
-- calculado del contenido); los pedidos de Tema 07 son aleatorios (version 4), asi que la version alcanza.
UPDATE teoricos.items
SET origin_source = CASE
        WHEN substring(origin_generation_request_id::text, 15, 1) = '3' THEN 'FILE'
        ELSE 'GENERATOR'
    END
WHERE origin_generation_request_id IS NOT NULL;

-- El origen va con el origin: una pregunta cargada a mano no tiene ninguno de los dos.
ALTER TABLE teoricos.items
    ADD CONSTRAINT ck_items_origin_source_with_origin
        CHECK ((origin_generation_request_id IS NULL) = (origin_source IS NULL));

COMMENT ON TABLE teoricos.item_origin_source IS
    'Origenes validos de una pregunta importada: el generador de Tema 07 (HU84) o un archivo (HU93, HU108).';
COMMENT ON COLUMN teoricos.items.origin_source IS
    'De donde vino el origin de la pregunta: GENERATOR o FILE; NULL si se cargo a mano (HU108).';
