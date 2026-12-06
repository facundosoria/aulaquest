-- HU-65, T-65.5: relaciones con tipo del catálogo de DEC-018 guardadas en Postgres, que es la fuente
-- de verdad de la estructura (DEC-021); el proyector las copia a Neo4j.
--
-- REQUIRES no vive acá: sigue en node_prerequisite y section_prerequisite, que leen el gate, el detector
-- de ciclos y el árbol de reglas (V28). Estas tablas solo guardan los cuatro tipos que no bloquean, así
-- que nada de lo que decide el desbloqueo tiene que filtrar por tipo. Es el mismo reparto del modelo de
-- Neo4j, donde REQUIRES es un operando de la regla y los demás son relaciones propias.
--
-- source_id y target_id siguen el sentido del catálogo: «el origen pertenece al destino», «el origen es
-- parte del destino». Una relación une dos piezas del mismo nivel (nodo con nodo o sección con sección)
-- y del mismo roadmap; eso último lo valida la aplicación, como en los prerrequisitos.
--
-- Baja lógica como el resto (RF-NFR-01): la restricción única incluye las filas dadas de baja, así que
-- volver a crear una relación borrada la restaura en vez de insertar otra.
CREATE TABLE node_relation (
    id              UUID PRIMARY KEY,
    roadmap_id      UUID NOT NULL REFERENCES roadmap (id),
    source_id       UUID NOT NULL REFERENCES node (id),
    target_id       UUID NOT NULL REFERENCES node (id),
    relation_type   VARCHAR(20) NOT NULL,
    label           VARCHAR(80),
    visible         BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at      TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_node_relation_type
        CHECK (relation_type IN ('RECOMMENDS', 'BELONGS_TO', 'RELATED_TO', 'PART_OF')),
    CONSTRAINT ck_node_relation_not_self CHECK (source_id <> target_id),
    CONSTRAINT uq_node_relation UNIQUE (source_id, target_id, relation_type)
);
CREATE INDEX idx_node_relation_roadmap ON node_relation (roadmap_id);
CREATE INDEX idx_node_relation_target ON node_relation (target_id);

CREATE TABLE section_relation (
    id              UUID PRIMARY KEY,
    roadmap_id      UUID NOT NULL REFERENCES roadmap (id),
    source_id       UUID NOT NULL REFERENCES section (id),
    target_id       UUID NOT NULL REFERENCES section (id),
    relation_type   VARCHAR(20) NOT NULL,
    label           VARCHAR(80),
    visible         BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at      TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_section_relation_type
        CHECK (relation_type IN ('RECOMMENDS', 'BELONGS_TO', 'RELATED_TO', 'PART_OF')),
    CONSTRAINT ck_section_relation_not_self CHECK (source_id <> target_id),
    CONSTRAINT uq_section_relation UNIQUE (source_id, target_id, relation_type)
);
CREATE INDEX idx_section_relation_roadmap ON section_relation (roadmap_id);
CREATE INDEX idx_section_relation_target ON section_relation (target_id);

-- Tipos que el profesor oculta en el mapa de un roadmap (HU-65 CA3). Incluye REQUIRES: ocultar sus
-- aristas no cambia el desbloqueo, solo el dibujo. Una fila vigente = tipo oculto.
CREATE TABLE roadmap_hidden_relation_type (
    id              UUID PRIMARY KEY,
    roadmap_id      UUID NOT NULL REFERENCES roadmap (id),
    relation_type   VARCHAR(20) NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at      TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_roadmap_hidden_relation_type
        CHECK (relation_type IN ('REQUIRES', 'RECOMMENDS', 'BELONGS_TO', 'RELATED_TO', 'PART_OF')),
    CONSTRAINT uq_roadmap_hidden_relation_type UNIQUE (roadmap_id, relation_type)
);
