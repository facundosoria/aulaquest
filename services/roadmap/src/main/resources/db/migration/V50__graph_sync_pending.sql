-- HT-18, T-18.3 (DEC-021): roadmaps con cambios de estructura que todavía no se copiaron a Neo4j.
--
-- Postgres es la fuente de verdad y Neo4j es una proyección. Cada transacción que cambia la estructura
-- (unidades, nodos, prerrequisitos, reglas, relaciones con tipo, tipos ocultos) deja acá la marca de su
-- roadmap antes de confirmar, así que nunca queda un cambio guardado sin su marca. El proyector copia el
-- roadmap entero y borra la marca solo si la copia terminó bien y nadie volvió a marcar mientras tanto
-- (marked_at no cambió).
--
-- Una fila por roadmap: volver a marcar actualiza marked_at en vez de sumar filas, así que la tabla no
-- crece aunque Neo4j esté caído mucho tiempo. attempts y last_error dejan ver los reintentos fallidos.
-- No lleva baja lógica: una marca no es un dato del curso, solo un trabajo pendiente.
CREATE TABLE graph_sync_pending (
    roadmap_id   UUID PRIMARY KEY REFERENCES roadmap (id),
    marked_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    attempts     INTEGER NOT NULL DEFAULT 0,
    last_error   VARCHAR(500),
    CONSTRAINT ck_graph_sync_pending_attempts CHECK (attempts >= 0)
);
CREATE INDEX idx_graph_sync_pending_marked_at ON graph_sync_pending (marked_at);
