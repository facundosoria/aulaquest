package com.utn.tpi.roadmap.layout;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.layout.LayoutDocument.Edge;
import com.utn.tpi.roadmap.layout.LayoutDocument.Region;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.TypedRelationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Copia el layout de un roadmap al clonar su estructura. */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RoadmapLayoutCloner {
    /** Tipo de extremo que corresponde a un nodo. */
    private static final String NODE = "node";
    /** Relación de prerrequisito. */
    private static final String REQUIRES = "REQUIRES";
    /** Documentos originales y copias. */
    private final RoadmapLayoutRepository layouts;
    /** Bloqueo y escritura del destino. */
    private final RoadmapLayoutStore store;
    /** Lector del documento persistido. */
    private final ObjectMapper json;
    /** Estructura original. */
    private final GraphService graph;
    /** Relaciones originales. */
    private final TypedRelationService relations;

    /** Remapea solo elementos y relaciones que siguen vigentes y se copiaron.
     * @param source roadmap original
     * @param target roadmap copiado
     * @param nodeIds nodos originales y copias
     * @param sectionIds secciones originales y copias
     * @param relationIds relaciones originales y copias
     * @param actor editor que solicita el clonado
     */
    public void copy(RoadmapRef source, RoadmapRef target, Map<UUID, UUID> nodeIds,
                     Map<UUID, UUID> sectionIds, Map<UUID, UUID> relationIds, UUID actor) {
        layouts.findById(source.requireRoadmapId()).ifPresent(row -> {
            LayoutDocument original = decode(row.getDocument());
            LayoutGraphIndex index = LayoutGraphIndex.of(graph.getRoadmap(source),
                    relations.list(source.requireRoadmapId()));
            List<Region> regions = original.regions().stream()
                    .filter(region -> index.containsRegion(region.regionId())
                            && sectionIds.containsKey(region.regionId()))
                    .map(region -> new Region(sectionIds.get(region.regionId()), region.offsetX(), region.offsetY()))
                    .toList();
            List<Edge> edges = original.edges().stream().filter(index::containsEdge)
                    .map(edge -> relink(edge, nodeIds, sectionIds, relationIds))
                    .filter(java.util.Objects::nonNull).toList();
            String document = encode(new LayoutDocument(regions, edges));
            store.replace(target, store.read(target).etag(), document, actor);
        });
    }

    private Edge relink(Edge edge, Map<UUID, UUID> nodes, Map<UUID, UUID> sections, Map<UUID, UUID> relationIds) {
        UUID source = (NODE.equals(edge.sourceType()) ? nodes : sections).get(edge.sourceId());
        UUID target = (NODE.equals(edge.targetType()) ? nodes : sections).get(edge.targetId());
        UUID relationId = edge.relationId() == null ? null : relationIds.get(edge.relationId());
        if (source == null || target == null || (edge.relationId() != null && relationId == null)) {
            return null;
        }
        String key = REQUIRES.equals(edge.kind())
                ? LayoutKeys.requires(edge.sourceType(), source, edge.targetType(), target)
                : LayoutKeys.relation(edge.kind(), relationId);
        return new Edge(key, edge.kind(), edge.sourceType(), source, edge.targetType(), target, relationId,
                edge.sourceSide(), edge.targetSide(), edge.waypoints(), edge.start(), edge.end(), edge.basis());
    }

    private LayoutDocument decode(String document) {
        return LayoutKeys.decode(json, document);
    }

    private String encode(LayoutDocument document) {
        return LayoutKeys.encode(json, document);
    }
}
