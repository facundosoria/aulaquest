-- PR #449 (revisión): generación de cada marca de graph_sync_pending.
--
-- El proyector borraba la marca solo si marked_at no había cambiado mientras copiaba (V50). Con varias
-- instancias, o con un reloj que no avanza, dos cambios seguidos del mismo roadmap podían quedar con el
-- mismo marked_at: la copia del primero borraba la marca del segundo y ese cambio no llegaba a Neo4j
-- hasta la reconciliación. generation la incrementa la base en cada nueva marca, con el lock de la fila,
-- así que dos marcas nunca comparten valor aunque vengan de instancias distintas; el proyector borra la
-- marca solo si la generación sigue siendo la que leyó. marked_at queda para ordenar y medir antigüedad.
ALTER TABLE graph_sync_pending ADD COLUMN generation BIGINT NOT NULL DEFAULT 1;
ALTER TABLE graph_sync_pending ADD CONSTRAINT ck_graph_sync_pending_generation CHECK (generation >= 1);
