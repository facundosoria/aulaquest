package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.UUID;

/**
 * Reporte de la reconstrucción y la reconciliación de Neo4j desde Postgres
 * (HT-18, T-18.2), para el ADMIN.
 */
// Un solo supresor para el archivo, como en RelationDtos: GraphReport tiene 6
// componentes y Checkstyle pide un @param por cada uno.
@SuppressWarnings("PMD.CommentSize")
public interface GraphAdminDtos {

    /**
     * Resultado de una pasada sobre todos los roadmaps.
     * @param checked roadmaps vigentes comparados
     * @param matching de esos, los que coinciden en las dos bases
     * @param different los que no coinciden, con qué difiere
     * @param removed roadmaps dados de baja en Postgres, que no se comparan
     * @param failures roadmaps que no se pudieron copiar o comparar
     * @param markedAgain roadmaps marcados para volver a copiarse
     */
    record GraphReport(int checked, int matching, List<RoadmapDifference> different,
                       @JsonProperty("removed_roadmaps") List<UUID> removed,
                       List<RoadmapFailure> failures,
                       @JsonProperty("marked_again") List<UUID> markedAgain) {
    }

    /**
     * Un roadmap que no coincide entre las dos bases.
     * @param roadmapId roadmap
     * @param differences qué falta o sobra, una línea por diferencia
     */
    record RoadmapDifference(@JsonProperty("roadmap_id") UUID roadmapId, List<String> differences) {
    }

    /**
     * Un roadmap que no se pudo copiar o comparar; los demás siguieron.
     * @param roadmapId roadmap
     * @param error causa
     */
    record RoadmapFailure(@JsonProperty("roadmap_id") UUID roadmapId, String error) {
    }
}
