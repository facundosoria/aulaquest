package com.utn.tpi.roadmap.graph.read;

import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.dtos.RuleDtoMapper;
import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.models.BoundaryNodeOrder;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.models.Roadmap;
import com.utn.tpi.roadmap.models.Section;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * El roadmap del editor y del mapa del alumno leído de Neo4j (HT-18,
 * T-18.6): la misma respuesta que arma GraphService desde Postgres.
 */
@Component
@RequiredArgsConstructor
public class Neo4jRoadmapReader {

    // Se arman los mismos modelos que salen de toModel() y la respuesta usa
    // RoadmapResponse.from, como con Postgres: si el JSON difiriera, sería
    // por los datos y no por dos formas distintas de escribirlo.

    /** Lectura del roadmap entero en Neo4j. */
    private final Neo4jStructureLoader loader;

    /**
     * Roadmap con sus unidades, nodos, requisitos planos y reglas.
     *
     * @param roadmapId roadmap
     * @return la respuesta del editor
     * @throws IllegalStateException si el roadmap no está en Neo4j
     */
    public RoadmapResponse roadmap(UUID roadmapId) {
        return loader.load(roadmapId)
                .map(Neo4jRoadmapReader::responseOf)
                .orElseThrow(() -> new IllegalStateException("El roadmap " + roadmapId + " no está en Neo4j"));
    }

    private static RoadmapResponse responseOf(Neo4jStructure structure) {
        Set<UUID> activeNodes = structure.activeNodeIds();
        Set<UUID> activeSections = structure.activeSectionIds();
        List<Section> sections = structure.activeSections().stream()
                .map(section -> sectionOf(section, structure.parentOf(section.getId()),
                        structure.activeNodesOf(section.getId())))
                .toList();
        Roadmap roadmap = Roadmap.builder()
                .id(structure.roadmap().id())
                .courseCohortId(structure.roadmap().courseCohortId())
                .archived(structure.roadmap().archived())
                .sections(sections)
                .build();
        Map<UUID, List<UUID>> nodeRequirements = new HashMap<>();
        Map<UUID, List<UUID>> sectionRequirements = new HashMap<>();
        Map<UUID, RuleDto> rules = new HashMap<>();
        structure.activeSections().forEach(section -> {
            sectionRequirements.put(section.getId(), activeOnly(section.getRequirementIds(), activeSections));
            putRule(rules, section.getId(), structure.rules().get(section.getId()),
                    RuleElementType.SECTION, activeNodes, activeSections);
            structure.activeNodesOf(section.getId()).forEach(node -> {
                nodeRequirements.put(node.getId(), activeOnly(node.getRequirementIds(), activeNodes));
                putRule(rules, node.getId(), structure.rules().get(node.getId()),
                        RuleElementType.NODE, activeNodes, activeSections);
            });
        });
        return RoadmapResponse.from(roadmap, nodeRequirements, sectionRequirements, rules);
    }

    // Igual que PrerequisiteReader: el editor sólo ve los requisitos vigentes.
    private static List<UUID> activeOnly(List<UUID> requirementIds, Set<UUID> active) {
        return requirementIds.stream().filter(active::contains).toList();
    }

    // Igual que UnlockRuleService.rulesOf: sin las hojas caídas y sin clave
    // si no queda nada que exigir. Una hoja de nodo dentro de una regla de
    // unidad (o al revés) se poda contra su propio conjunto de vigentes.
    private static void putRule(Map<UUID, RuleDto> rules, UUID ownerId, RuleGroup rule,
                                RuleElementType ownerType, Set<UUID> activeNodes, Set<UUID> activeSections) {
        if (rule == null) {
            return;
        }
        RuleGroup pruned = rule.prune(ownerType, activeNodes::contains, activeSections::contains);
        if (!pruned.isEmpty()) {
            rules.put(ownerId, RuleDtoMapper.toDto(pruned));
        }
    }

    private static Section sectionOf(GraphSection section, UUID parentId, List<GraphNode> nodes) {
        return Section.builder()
                .id(section.getId())
                .parentSectionId(parentId)
                .name(section.getName())
                .sortOrder(section.getSortOrder())
                .courseSectionId(section.getCourseSectionId())
                .visible(section.isVisible())
                .availableFrom(section.getAvailableFrom())
                .availableUntil(section.getAvailableUntil())
                .biome(section.getBiome())
                .prerequisiteMode(section.getPrerequisiteMode())
                .nodes(nodes.stream().map(node -> nodeOf(node, section.getId())).sorted(BoundaryNodeOrder.NODES).toList())
                .build();
    }

    private static Node nodeOf(GraphNode node, UUID sectionId) {
        return Node.builder()
                .id(node.getId())
                .sectionId(sectionId)
                .type(node.getType())
                .name(node.getName())
                .sortOrder(node.getSortOrder())
                .challengeId(node.getChallengeId())
                .mandatory(node.isMandatory())
                .livesPolicy(node.getLivesPolicy())
                .prerequisiteMode(node.getPrerequisiteMode())
                .available(node.isAvailable())
                .availableFrom(node.getAvailableFrom())
                .availableUntil(node.getAvailableUntil())
                .allowedRetries(node.getAllowedRetries())
                .timeLimitMinutes(node.getTimeLimitMinutes())
                .allowedItemEffects(node.getAllowedItemEffects())
                .usesAi(node.getUsesAi())
                .aiMode(node.getAiMode())
                .agentLevel(node.getAgentLevel())
                .aiRoles(node.getAiRoles())
                .challengeUnavailable(node.isChallengeUnavailable())
                .challengePublished(node.isChallengePublished())
                .contentId(node.getContentId())
                .iconKey(node.getIconKey())
                .description(node.getDescription())
                .difficulty(node.getDifficulty())
                .resourceUrl(node.getResourceUrl())
                .resourceType(node.getResourceType())
                .positionX(node.getX())
                .positionY(node.getY())
                .biome(node.getBiome())
                .build();
    }
}
