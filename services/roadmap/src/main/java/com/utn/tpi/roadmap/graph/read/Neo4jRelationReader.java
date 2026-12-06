package com.utn.tpi.roadmap.graph.read;

import com.utn.tpi.roadmap.dtos.RelationDtos.HiddenTypesResponse;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.read.Neo4jStructure.Link;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Las relaciones y los tipos ocultos de un roadmap leídos de Neo4j (HT-18,
 * T-18.6): lo mismo que TypedRelationService responde desde Postgres.
 */
@Component
@RequiredArgsConstructor
public class Neo4jRelationReader {

    /** Lectura del roadmap entero en Neo4j. */
    private final Neo4jStructureLoader loader;

    /**
     * Relaciones entre piezas vigentes, en el orden de /relations: primero
     * los requires (de nodos y de unidades) y después las informativas.
     *
     * @param roadmapId roadmap
     * @return las relaciones
     * @throws IllegalStateException si el roadmap no está en Neo4j
     */
    public List<RelationResponse> list(UUID roadmapId) {
        List<Link> links = structureOf(roadmapId).links();
        return Stream.of(
                        requires(links, RelationElement.NODE),
                        requires(links, RelationElement.SECTION),
                        informative(links, RelationElement.NODE),
                        informative(links, RelationElement.SECTION))
                .flatMap(List::stream)
                .toList();
    }

    /**
     * Tipos ocultos del roadmap, en el orden del catálogo.
     *
     * @param roadmapId roadmap
     * @return los tipos ocultos
     * @throws IllegalStateException si el roadmap no está en Neo4j
     */
    public HiddenTypesResponse hiddenTypes(UUID roadmapId) {
        return new HiddenTypesResponse(roadmapId, structureOf(roadmapId).roadmap().hiddenTypes());
    }

    private Neo4jStructure structureOf(UUID roadmapId) {
        return loader.load(roadmapId)
                .orElseThrow(() -> new IllegalStateException("El roadmap " + roadmapId + " no está en Neo4j"));
    }

    // Una arista plana sale de la pieza que exige; el requires de la API va
    // al revés, de la pieza exigida a la que la pide (RelationResponse.requires).
    private static List<RelationResponse> requires(List<Link> links, RelationElement element) {
        return links.stream()
                .filter(of(element).and(link -> link.type() == RelationType.REQUIRES))
                .map(link -> new RelationResponse(link.id(), element, link.targetId(), link.sourceId(),
                        RelationType.REQUIRES, null, true, true))
                .toList();
    }

    private static List<RelationResponse> informative(List<Link> links, RelationElement element) {
        return links.stream()
                .filter(of(element).and(link -> link.type() != RelationType.REQUIRES))
                .map(link -> new RelationResponse(link.id(), element, link.sourceId(), link.targetId(),
                        link.type(), link.label(), link.visible(), link.type().affectsUnlock()))
                .toList();
    }

    private static Predicate<Link> of(RelationElement element) {
        return link -> link.element() == element;
    }
}
