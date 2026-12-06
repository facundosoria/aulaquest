package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.entities.HiddenRelationTypeEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.TypedRelationEntity;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.FlatRules;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.NodeData;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.RelationData;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.RoadmapData;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.SectionData;
import com.utn.tpi.roadmap.repositories.HiddenRelationTypeRepository;
import com.utn.tpi.roadmap.repositories.NodeRelationRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRelationRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.services.UnlockRuleService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Lee de Postgres la estructura vigente de un roadmap para copiarla a Neo4j
 * (T-18.3, DEC-021).
 */
@Component
@RequiredArgsConstructor
public class RoadmapStructureReader {

    // Las reglas salen de UnlockRuleService, el mismo que usa el gate: el
    // árbol guardado o, si nunca se guardó uno, el modo y la lista plana.
    // Así Neo4j tiene exactamente la regla que se evalúa hoy.

    /** Roadmaps vigentes. */
    private final RoadmapRepository roadmaps;

    /** Unidades vigentes. */
    private final SectionRepository sections;

    /** Regla efectiva de cada nodo y unidad. */
    private final UnlockRuleService unlockRules;

    /** Relaciones informativas entre nodos. */
    private final NodeRelationRepository nodeRelations;

    /** Relaciones informativas entre unidades. */
    private final SectionRelationRepository sectionRelations;

    /** Tipos ocultos por roadmap. */
    private final HiddenRelationTypeRepository hiddenTypes;

    /** Si hay árbol guardado y las aristas planas (T-18.6). */
    private final FlatRulesReader flatRules;

    /** Lectura de las piezas dadas de baja, que las entidades no muestran. */
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Foto de la estructura vigente del roadmap.
     *
     * @param roadmapId roadmap a copiar
     * @return la foto, o vacía si el roadmap no existe o está dado de baja
     */
    @Transactional(readOnly = true)
    public Optional<RoadmapSnapshot> read(UUID roadmapId) {
        return roadmaps.findById(roadmapId).map(this::snapshotOf);
    }

    private RoadmapSnapshot snapshotOf(RoadmapEntity roadmap) {
        List<SectionEntity> active = sections.findByRoadmapOrderBySortOrderAsc(roadmap);
        Set<UUID> activeSections = active.stream().map(SectionEntity::getId).collect(Collectors.toSet());
        Set<UUID> activeNodes = active.stream()
                .flatMap(section -> section.getNodes().stream())
                .map(NodeEntity::getId)
                .collect(Collectors.toSet());
        Map<UUID, FlatRules> flatOfNodes = flatRules.ofNodes(activeNodes);
        Map<UUID, FlatRules> flatOfSections = flatRules.ofSections(activeSections);
        List<SectionData> sectionData = active.stream()
                .map(section -> sectionOf(section, flatOfSections, flatOfNodes))
                .toList();
        List<RelationData> relations = new java.util.ArrayList<>();
        relations.addAll(relationsOf(nodeRelations.findByRoadmapIdOrderByCreatedAtAsc(roadmap.getId()),
                RelationElement.NODE, activeNodes));
        relations.addAll(relationsOf(sectionRelations.findByRoadmapIdOrderByCreatedAtAsc(roadmap.getId()),
                RelationElement.SECTION, activeSections));
        Set<RelationType> hidden = EnumSet.noneOf(RelationType.class);
        hiddenTypes.findByRoadmapId(roadmap.getId()).stream()
                .map(HiddenRelationTypeEntity::getRelationType)
                .forEach(hidden::add);
        RoadmapData data = new RoadmapData(roadmap.getId(), roadmap.getCourseCohortId(), roadmap.isPrimary(),
                roadmap.getName(), roadmap.isArchived(), roadmap.getCreatedAt());
        return new RoadmapSnapshot(data, sectionData, relations, hidden, deletedIdsOf(roadmap.getId()));
    }

    private SectionData sectionOf(SectionEntity section, Map<UUID, FlatRules> flatOfSections,
                                  Map<UUID, FlatRules> flatOfNodes) {
        List<NodeData> nodes = section.getNodes().stream()
                .map(node -> nodeOf(node, flatOfNodes.getOrDefault(node.getId(), FlatRules.NONE)))
                .toList();
        return new SectionData(section.toModel(), section.getCreatedAt(),
                unlockRules.sectionRule(section.getId(), section.getPrerequisiteMode()), nodes,
                flatOfSections.getOrDefault(section.getId(), FlatRules.NONE));
    }

    private NodeData nodeOf(NodeEntity node, FlatRules flat) {
        return new NodeData(node.toModel(), node.getCreatedAt(),
                unlockRules.nodeRule(node.getId(), node.getPrerequisiteMode()), flat);
    }

    // Igual que el listado de relaciones de la API: una relación con una pieza
    // dada de baja no se copia, y vuelve si la pieza vuelve (HU-17).
    private static List<RelationData> relationsOf(List<? extends TypedRelationEntity> stored,
                                                  RelationElement element, Set<UUID> activeIds) {
        return stored.stream()
                .filter(relation -> activeIds.contains(relation.getSourceId())
                        && activeIds.contains(relation.getTargetId()))
                .map(relation -> new RelationData(relation.getId(), element, relation.getSourceId(),
                        relation.getTargetId(), relation.getRelationType(), relation.getLabel(),
                        relation.isVisible(), relation.getCreatedAt()))
                .toList();
    }

    private Set<UUID> deletedIdsOf(UUID roadmapId) {
        MapSqlParameterSource params = new MapSqlParameterSource("roadmapId", roadmapId);
        Set<UUID> deleted = new HashSet<>(jdbc.queryForList(
                "SELECT id FROM section WHERE roadmap_id = :roadmapId AND deleted_at IS NOT NULL", params, UUID.class));
        deleted.addAll(jdbc.queryForList("SELECT n.id FROM node n JOIN section s ON s.id = n.section_id "
                + "WHERE s.roadmap_id = :roadmapId AND (n.deleted_at IS NOT NULL OR s.deleted_at IS NOT NULL)",
                params, UUID.class));
        return deleted;
    }
}
