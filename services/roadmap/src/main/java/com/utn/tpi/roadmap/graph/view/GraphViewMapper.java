package com.utn.tpi.roadmap.graph.view;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphLayout;
import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphView;
import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphViewNode;
import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphViewSection;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.graph.model.RelationType;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Arma la vista de grafo sin tocar la base (HT-18, T-18.5): el profesor ve
 * todo; el alumno, sólo lo visible de las unidades que le tocan.
 */
public final class GraphViewMapper {

    private GraphViewMapper() {
    }

    /**
     * Vista completa, para editar.
     *
     * @param source las tres lecturas del roadmap
     * @return el grafo con todas las piezas y aristas
     */
    public static GraphView toProfessorView(GraphSource source) {
        return view(source, flatten(source.roadmap().sections(), section -> true), source.relations(),
                source.hiddenTypes());
    }

    /**
     * Vista del alumno, con la misma regla que GET /courses/{courseId}.
     *
     * @param source las tres lecturas del roadmap
     * @param sectionInView unidades de su comisión; todas si no hay filtro
     * @return el grafo sin piezas ni aristas que el alumno no ve
     */
    public static GraphView toStudentView(GraphSource source, Predicate<UUID> sectionInView) {
        List<SectionResponse> sections = flatten(source.roadmap().sections(),
                section -> section.visible() && sectionInView.test(section.id()));
        Set<UUID> sectionIds = sections.stream().map(SectionResponse::id).collect(Collectors.toSet());
        Set<UUID> nodeIds = sections.stream()
                .flatMap(section -> section.nodes().stream())
                .map(NodeResponse::id)
                .collect(Collectors.toSet());
        // Ocultar un tipo, también requires, sólo cambia el dibujo (HU-65 CA3).
        List<RelationResponse> edges = source.relations().stream()
                .filter(RelationResponse::visible)
                .filter(edge -> !source.hiddenTypes().contains(edge.relationType()))
                .filter(edge -> bothEndsIn(edge, edge.element() == RelationElement.NODE ? nodeIds : sectionIds))
                .toList();
        // Las aristas ya vienen filtradas: la lista de tipos ocultos es
        // configuración del editor (/hidden-relation-types) y no le llega.
        return view(source, sections, edges, List.of());
    }

    /**
     * Raíces y zonas, a cualquier profundidad, en una sola lista (T-58.2).
     *
     * @param roots unidades raíz del roadmap, con sus zonas
     * @param shown qué se dibuja; una sección que no pasa se lleva sus zonas
     * @return cada sección que pasa seguida de sus zonas que pasan
     */
    private static List<SectionResponse> flatten(List<SectionResponse> roots, Predicate<SectionResponse> shown) {
        return roots.stream()
                .filter(shown)
                .flatMap(root -> Stream.concat(Stream.of(root), flatten(root.subsections(), shown).stream()))
                .toList();
    }

    private static GraphView view(GraphSource source, List<SectionResponse> sections,
                                  List<RelationResponse> edges, List<RelationType> hiddenTypes) {
        List<GraphViewNode> nodes = sections.stream()
                .flatMap(section -> section.nodes().stream().map(node -> nodeOf(section.id(), node)))
                .toList();
        List<GraphViewSection> groups = sections.stream().map(GraphViewMapper::sectionOf).toList();
        return new GraphView(source.roadmap().id(), source.roadmap().courseCohortId(), nodes, edges,
                new GraphLayout(groups, hiddenTypes));
    }

    private static GraphViewNode nodeOf(UUID sectionId, NodeResponse node) {
        NodeRequest data = node.data();
        return new GraphViewNode(node.id(), sectionId, data.type(), data.name(), data.sortOrder(),
                data.mandatory(), node.available(), node.challengePublished(), data.livesPolicyOrDefault(),
                data.iconKey(), data.positionX(), data.positionY());
    }

    private static GraphViewSection sectionOf(SectionResponse section) {
        return new GraphViewSection(section.id(), section.name(), section.sortOrder(), section.visible(),
                section.biome(), section.parentSectionId());
    }

    private static boolean bothEndsIn(RelationResponse edge, Set<UUID> ids) {
        return ids.contains(edge.sourceId()) && ids.contains(edge.targetId());
    }
}
