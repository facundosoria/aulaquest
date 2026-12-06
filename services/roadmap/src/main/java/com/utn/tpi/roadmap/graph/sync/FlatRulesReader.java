package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.entities.BaseEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.FlatEdge;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.FlatRules;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Forma plana de las reglas de un roadmap, en lote (T-18.6): si hay árbol
 * guardado y las aristas planas, para copiarlas a Neo4j tal como están.
 */
@Component
@RequiredArgsConstructor
public class FlatRulesReader {

    // Las mismas lecturas que la caché del gate (RoadmapRulesLoader): una
    // consulta por tipo de dato, nunca una por nodo.

    /** Árboles guardados. */
    private final RuleTreeStore ruleStore;

    /** Aristas planas entre nodos. */
    private final NodePrerequisiteRepository nodePrerequisites;

    /** Aristas planas entre unidades. */
    private final SectionPrerequisiteRepository sectionPrerequisites;

    /**
     * Forma plana de cada nodo.
     *
     * @param nodeIds nodos vigentes del roadmap
     * @return la forma plana de cada nodo pedido
     */
    public Map<UUID, FlatRules> ofNodes(Collection<UUID> nodeIds) {
        if (nodeIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, RuleGroup> stored = ruleStore.findAll(nodeIds, RuleOwnerType.NODE);
        Map<UUID, List<NodePrerequisiteEntity>> edges = nodePrerequisites.findByNodeIdIn(nodeIds).stream()
                .collect(Collectors.groupingBy(NodePrerequisiteEntity::getNodeId));
        Set<UUID> active = Set.copyOf(nodeIds);
        return nodeIds.stream().distinct().collect(Collectors.toMap(Function.identity(),
                id -> flatOf(stored.get(id), edges.getOrDefault(id, List.of()),
                        NodePrerequisiteEntity::getPrerequisiteNodeId, active)));
    }

    /**
     * Forma plana de cada unidad.
     *
     * @param sectionIds unidades vigentes del roadmap
     * @return la forma plana de cada unidad pedida
     */
    public Map<UUID, FlatRules> ofSections(Collection<UUID> sectionIds) {
        if (sectionIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, RuleGroup> stored = ruleStore.findAll(sectionIds, RuleOwnerType.SECTION);
        Map<UUID, List<SectionPrerequisiteEntity>> edges = sectionPrerequisites.findBySectionIdIn(sectionIds)
                .stream()
                .collect(Collectors.groupingBy(SectionPrerequisiteEntity::getSectionId));
        Set<UUID> active = Set.copyOf(sectionIds);
        return sectionIds.stream().distinct().collect(Collectors.toMap(Function.identity(),
                id -> flatOf(stored.get(id), edges.getOrDefault(id, List.of()),
                        SectionPrerequisiteEntity::getPrerequisiteSectionId, active)));
    }

    // La lista cruda incluye las piezas dadas de baja porque el gate la lee
    // así; las aristas, sólo las que unen dos piezas vigentes, como /relations.
    private static <E extends BaseEntity> FlatRules flatOf(RuleGroup storedTree, List<E> edges,
                                                           Function<E, UUID> target, Set<UUID> active) {
        return new FlatRules(storedTree != null,
                edges.stream().map(target).toList(),
                edges.stream()
                        .filter(edge -> active.contains(target.apply(edge)))
                        .map(edge -> new FlatEdge(edge.getId(), target.apply(edge), edge.getCreatedAt()))
                        .toList(), storedTree);
    }
}
