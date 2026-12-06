package com.utn.tpi.roadmap.services.rulecache;

import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Arma la foto de las reglas de un roadmap en pocas consultas en lote
 * (T-18.4), con los mismos filtros de baja que leen los repositorios.
 */
@Component
@RequiredArgsConstructor
public class RoadmapRulesLoader {

    /** Roadmap de un nodo o una unidad, también dados de baja. */
    private static final String ROADMAP_OF = "SELECT roadmap_id FROM section WHERE id = :id "
            + "UNION SELECT s.roadmap_id FROM node n JOIN section s ON s.id = n.section_id WHERE n.id = :id";

    /** Nodos vigentes del roadmap y su modo. */
    private static final String ACTIVE_NODES = "SELECT n.id, n.prerequisite_mode FROM node n "
            + "JOIN section s ON s.id = n.section_id WHERE s.roadmap_id = :roadmapId AND n.deleted_at IS NULL";

    /** Unidades vigentes del roadmap, su modo, su visibilidad y su padre. */
    private static final String ACTIVE_SECTIONS = "SELECT id, prerequisite_mode, visible, parent_section_id "
            + "FROM section WHERE roadmap_id = :roadmapId AND deleted_at IS NULL";

    /** Todos los nodos del roadmap. */
    private static final String ALL_NODES = "SELECT n.id FROM node n JOIN section s ON s.id = n.section_id "
            + "WHERE s.roadmap_id = :roadmapId";

    /** Todas las unidades del roadmap. */
    private static final String ALL_SECTIONS = "SELECT id FROM section WHERE roadmap_id = :roadmapId";

    /** Parámetro del roadmap en las consultas. */
    private static final String ROADMAP_ID = "roadmapId";

    /** Árboles guardados. */
    private final RuleTreeStore ruleStore;

    /** Aristas planas entre nodos. */
    private final NodePrerequisiteRepository nodePrerequisites;

    /** Aristas planas entre unidades. */
    private final SectionPrerequisiteRepository sectionPrerequisites;

    /** Lecturas en lote por SQL. */
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Roadmap al que pertenece un nodo o una unidad.
     * @param ownerId nodo o unidad
     * @return el roadmap, o null si no existe
     */
    public UUID roadmapOf(UUID ownerId) {
        List<UUID> found = jdbc.queryForList(ROADMAP_OF, new MapSqlParameterSource("id", ownerId), UUID.class);
        return found.isEmpty() ? null : found.get(0);
    }

    /**
     * Foto de las reglas vigentes del roadmap.
     * @param roadmapId roadmap
     * @return la foto; sin piezas si el roadmap está vacío
     */
    public RoadmapRules load(UUID roadmapId) {
        MapSqlParameterSource params = new MapSqlParameterSource(ROADMAP_ID, roadmapId);
        Map<UUID, PrerequisiteMode> nodeModes = new HashMap<>();
        jdbc.query(ACTIVE_NODES, params, row -> {
            nodeModes.put(row.getObject("id", UUID.class), modeOf(row.getString("prerequisite_mode")));
        });
        Map<UUID, PrerequisiteMode> sectionModes = new HashMap<>();
        Set<UUID> visibleSections = new HashSet<>();
        Map<UUID, UUID> parents = new HashMap<>();
        jdbc.query(ACTIVE_SECTIONS, params, row -> {
            UUID id = row.getObject("id", UUID.class);
            sectionModes.put(id, modeOf(row.getString("prerequisite_mode")));
            if (row.getBoolean("visible")) {
                visibleSections.add(id);
            }
            UUID parent = row.getObject("parent_section_id", UUID.class);
            if (parent != null) {
                parents.put(id, parent);
            }
        });
        // All ancestors matter for nested zones, independently of HashSet iteration order.
        Set<UUID> requirements = RoadmapRules.visibleWithAncestors(visibleSections, parents);
        return new RoadmapRules(roadmapId,
                owners(nodeModes, treesOf(nodeModes.keySet(), RuleOwnerType.NODE), nodeFlatOf(nodeModes.keySet())),
                owners(sectionModes, treesOf(sectionModes.keySet(), RuleOwnerType.SECTION),
                        sectionFlatOf(sectionModes.keySet())),
                Set.copyOf(jdbc.queryForList(ALL_NODES, params, UUID.class)),
                Set.copyOf(jdbc.queryForList(ALL_SECTIONS, params, UUID.class)), requirements, parents);
    }

    private Map<UUID, RuleGroup> treesOf(Set<UUID> ownerIds, RuleOwnerType type) {
        return ownerIds.isEmpty() ? Map.of() : ruleStore.findAll(ownerIds, type);
    }

    private Map<UUID, List<UUID>> nodeFlatOf(Set<UUID> nodeIds) {
        if (nodeIds.isEmpty()) {
            return Map.of();
        }
        return nodePrerequisites.findByNodeIdIn(nodeIds).stream()
                .collect(Collectors.groupingBy(NodePrerequisiteEntity::getNodeId,
                        Collectors.mapping(NodePrerequisiteEntity::getPrerequisiteNodeId, Collectors.toList())));
    }

    private Map<UUID, List<UUID>> sectionFlatOf(Set<UUID> sectionIds) {
        if (sectionIds.isEmpty()) {
            return Map.of();
        }
        return sectionPrerequisites.findBySectionIdIn(sectionIds).stream()
                .collect(Collectors.groupingBy(SectionPrerequisiteEntity::getSectionId,
                        Collectors.mapping(SectionPrerequisiteEntity::getPrerequisiteSectionId,
                                Collectors.toList())));
    }

    private static Map<UUID, OwnerRules> owners(Map<UUID, PrerequisiteMode> modes, Map<UUID, RuleGroup> trees,
                                                Map<UUID, List<UUID>> flat) {
        return modes.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                entry -> new OwnerRules(trees.get(entry.getKey()), entry.getValue(),
                        flat.getOrDefault(entry.getKey(), List.of()))));
    }

    private static PrerequisiteMode modeOf(String stored) {
        return stored == null ? PrerequisiteMode.AND : PrerequisiteMode.valueOf(stored);
    }
}
