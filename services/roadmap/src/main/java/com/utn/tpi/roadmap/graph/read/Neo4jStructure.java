package com.utn.tpi.roadmap.graph.read;

import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.rules.RuleGroup;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Un roadmap tal como está en Neo4j (T-18.6): lo que leen el editor y
 * /relations cuando la lectura desde Neo4j está encendida. B4 reutiliza
 * las reglas crudas para el gate, sin cambiar su semántica.
 *
 * @param roadmap datos del roadmap
 * @param sections todas las unidades, también las dadas de baja, por orden
 * @param nodesBySection nodos de cada unidad, también los de baja, por orden
 * @param rules regla de cada dueño vigente, sin podar
 * @param links aristas planas e informativas entre piezas vigentes, por alta
 * @param parentOf unidad de cada zona (T-58.2); las raíces no están
 */
@SuppressWarnings("PMD.CommentSize")
public record Neo4jStructure(RoadmapData roadmap, List<GraphSection> sections,
                             Map<UUID, List<GraphNode>> nodesBySection, Map<UUID, RuleGroup> rules,
                             List<Link> links, Map<UUID, UUID> parentOf) {

    /**
     * Copias defensivas.
     */
    public Neo4jStructure {
        sections = List.copyOf(sections);
        nodesBySection = Map.copyOf(nodesBySection);
        rules = Map.copyOf(rules);
        links = List.copyOf(links);
        parentOf = Map.copyOf(parentOf);
    }

    /**
     * Unidad que contiene a una zona.
     *
     * @param sectionId unidad o zona
     * @return el id de la unidad, o null si es raíz
     */
    public UUID parentOf(UUID sectionId) {
        return parentOf.get(sectionId);
    }

    /**
     * Unidades vigentes, por orden.
     *
     * @return las unidades sin baja lógica
     */
    public List<GraphSection> activeSections() {
        return sections.stream().filter(section -> section.getDeletedAt() == null).toList();
    }

    /**
     * Nodos vigentes de una unidad vigente, por orden.
     *
     * @param sectionId unidad
     * @return los nodos sin baja lógica
     */
    public List<GraphNode> activeNodesOf(UUID sectionId) {
        return nodesBySection.getOrDefault(sectionId, List.of()).stream()
                .filter(node -> node.getDeletedAt() == null)
                .toList();
    }

    /**
     * Ids de los nodos vigentes de las unidades vigentes.
     *
     * @return los ids
     */
    public Set<UUID> activeNodeIds() {
        return activeSections().stream()
                .flatMap(section -> activeNodesOf(section.getId()).stream())
                .map(GraphNode::getId)
                .collect(Collectors.toSet());
    }

    /**
     * Ids de las unidades vigentes.
     *
     * @return los ids
     */
    public Set<UUID> activeSectionIds() {
        return activeSections().stream().map(GraphSection::getId).collect(Collectors.toSet());
    }

    /**
     * Datos propios del roadmap.
     *
     * @param id roadmap
     * @param courseCohortId cohorte del curso
     * @param archived si el curso está archivado
     * @param hiddenTypes tipos de relación ocultos
     */
    public record RoadmapData(UUID id, UUID courseCohortId, boolean archived, List<RelationType> hiddenTypes) {

        /**
         * Copia defensiva.
         */
        public RoadmapData {
            hiddenTypes = List.copyOf(hiddenTypes);
        }
    }

    /**
     * Una arista entre dos piezas: plana ({@code REQUIRES}) o informativa.
     *
     * @param id arista
     * @param element si une nodos o unidades
     * @param sourceId pieza de la que sale
     * @param targetId pieza a la que llega
     * @param type tipo del catálogo; REQUIRES para las planas
     * @param label nombre propio o null
     * @param visible si el alumno la ve
     */
    public record Link(UUID id, RelationElement element, UUID sourceId, UUID targetId, RelationType type,
                       String label, boolean visible) {
    }
}
