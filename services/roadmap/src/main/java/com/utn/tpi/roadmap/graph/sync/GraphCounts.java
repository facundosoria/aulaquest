package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphRoadmap;
import com.utn.tpi.roadmap.graph.model.GraphRule;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.model.GroupOperand;
import com.utn.tpi.roadmap.graph.model.RelationType;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Lo vigente de un roadmap en Neo4j (HT-18, T-18.2): unidades y nodos por id,
 * grupos de reglas, relaciones con tipo y aristas planas por cantidad, más la
 * huella canónica que detecta corrupción semántica.
 *
 * @param sectionIds unidades vigentes
 * @param nodeIds nodos vigentes de esas unidades
 * @param rules grupos de reglas, contando los anidados
 * @param relations relaciones informativas entre piezas vigentes
 * @param flatPrerequisites aristas planas entre piezas vigentes (T-18.6)
 * @param subsections aristas HAS_SUBSECTION entre unidades y zonas vigentes
 * @param memberships unidad de cada nodo vigente
 * @param digest huella canónica de todo el contenido proyectado
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record GraphCounts(Set<UUID> sectionIds, Set<UUID> nodeIds, long rules, long relations,
                          long flatPrerequisites, long subsections, Set<Membership> memberships,
                          RoadmapDigest digest) {

    /**
     * Copias defensivas.
     */
    public GraphCounts {
        sectionIds = Set.copyOf(sectionIds);
        nodeIds = Set.copyOf(nodeIds);
        memberships = Set.copyOf(memberships);
        digest = digest == null ? RoadmapDigest.empty() : digest;
    }

    /**
     * Conteos sin comparar la pertenencia de los nodos (tests anteriores).
     *
     * @param effectiveSectionIds unidades vigentes
     * @param effectiveNodeIds nodos vigentes
     * @param ruleGroups grupos de reglas
     * @param informativeRelations relaciones informativas
     * @param flatEdges aristas planas
     * @param zoneLinks aristas de zona
     */
    public GraphCounts(Set<UUID> effectiveSectionIds, Set<UUID> effectiveNodeIds, long ruleGroups,
                       long informativeRelations, long flatEdges, long zoneLinks) {
        this(effectiveSectionIds, effectiveNodeIds, ruleGroups, informativeRelations, flatEdges, zoneLinks,
                Set.of(), RoadmapDigest.empty());
    }

    /**
     * Conteos con pertenencia y sin huella (comparaciones anteriores).
     *
     * @param effectiveSectionIds unidades vigentes
     * @param effectiveNodeIds nodos vigentes
     * @param ruleGroups grupos de reglas
     * @param informativeRelations relaciones informativas
     * @param flatEdges aristas planas
     * @param zoneLinks aristas de zona
     * @param nodeMemberships unidad de cada nodo vigente
     */
    public GraphCounts(Set<UUID> effectiveSectionIds, Set<UUID> effectiveNodeIds, long ruleGroups,
                       long informativeRelations, long flatEdges, long zoneLinks, Set<Membership> nodeMemberships) {
        this(effectiveSectionIds, effectiveNodeIds, ruleGroups, informativeRelations, flatEdges, zoneLinks,
                nodeMemberships, RoadmapDigest.empty());
    }

    /**
     * Lo que el proyector tiene que dejar en Neo4j para este grafo.
     *
     * @param roadmap grafo que arma el mapper desde la foto de Postgres
     * @return ids y cantidades esperados
     */
    public static GraphCounts expected(GraphRoadmap roadmap) {
        // Se cuenta sobre el grafo del mapper y no sobre Postgres: así entran
        // sus mismas reglas (una hoja hacia una pieza dada de baja no se copia,
        // una regla vacía no crea grupo).
        Set<UUID> sections = roadmap.getSections().stream().map(GraphSection::getId).collect(Collectors.toSet());
        Set<UUID> nodes = roadmap.getSections().stream()
                .flatMap(section -> section.getNodes().stream())
                .map(GraphNode::getId)
                .collect(Collectors.toSet());
        long rules = roadmap.getSections().stream()
                .mapToLong(section -> groupsOf(section.getUnlockedBy())
                        + section.getNodes().stream().mapToLong(node -> groupsOf(node.getUnlockedBy())).sum())
                .sum();
        long relations = roadmap.getSections().stream()
                .mapToLong(section -> relationsOf(section)
                        + section.getNodes().stream().mapToLong(GraphCounts::relationsOf).sum())
                .sum();
        long flat = roadmap.getSections().stream()
                .mapToLong(section -> section.getFlatPrerequisites().size()
                        + section.getNodes().stream().mapToLong(node -> node.getFlatPrerequisites().size()).sum())
                .sum();
        // Sin esta cuenta, un grafo copiado antes de HAS_SUBSECTION pasaba la
        // reconciliación: ahora se marca y la próxima copia lo completa.
        long subsections = roadmap.getSections().stream()
                .mapToLong(section -> section.getSubsections().size())
                .sum();
        Set<Membership> memberships = roadmap.getSections().stream()
                .flatMap(section -> section.getNodes().stream()
                        .map(node -> new Membership(section.getId(), node.getId())))
                .collect(Collectors.toSet());
        return new GraphCounts(sections, nodes, rules, relations, flat, subsections, memberships,
                RoadmapDigest.expected(roadmap));
    }

    /**
     * Un nodo vigente en su unidad.
     *
     * @param sectionId unidad que lo contiene
     * @param nodeId nodo contenido
     */
    public record Membership(UUID sectionId, UUID nodeId) {
    }

    private static long groupsOf(GraphRule rule) {
        if (rule == null) {
            return 0;
        }
        return 1 + rule.getGroupOperands().stream().map(GroupOperand::getTarget).mapToLong(GraphCounts::groupsOf)
                .sum();
    }

    private static long relationsOf(GraphSection section) {
        return RelationType.informative().stream().mapToLong(type -> section.relations(type).size()).sum();
    }

    private static long relationsOf(GraphNode node) {
        return RelationType.informative().stream().mapToLong(type -> node.relations(type).size()).sum();
    }
}
