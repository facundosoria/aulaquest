package com.utn.tpi.roadmap.graph.sync;

import java.util.Set;
import java.util.UUID;

/**
 * Evento de Spring: se confirmó una transacción que cambió la estructura de
 * estos roadmaps, y su marca ya está guardada (T-18.3).
 *
 * @param roadmapIds roadmaps a copiar a Neo4j
 */
public record GraphStructureChanged(Set<UUID> roadmapIds) {
}
