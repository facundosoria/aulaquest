package com.utn.tpi.roadmap.services.rulecache;

import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.StoredRuleDocument;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.read.Neo4jStructure;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleGroup;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Converts the projected raw structure into the gate's existing rule snapshot. */
final class Neo4jRulesMapper {

    private Neo4jRulesMapper() {
    }

    /**
     * Keeps raw flat requirements distinct from explicitly stored rule trees.
     * @param structure complete projected roadmap
     * @return immutable rules with the same meaning as the Postgres snapshot
     */
    static RoadmapRules from(Neo4jStructure structure) {
        List<GraphNode> allNodes = structure.nodesBySection().values().stream().flatMap(List::stream).toList();
        Map<UUID, OwnerRules> nodes = allNodes.stream().filter(node -> node.getDeletedAt() == null)
                .collect(Collectors.toMap(GraphNode::getId, Neo4jRulesMapper::nodeRules));
        Map<UUID, OwnerRules> sections = structure.sections().stream()
                .filter(section -> section.getDeletedAt() == null)
                .collect(Collectors.toMap(GraphSection::getId, Neo4jRulesMapper::sectionRules));
        Set<UUID> visible = structure.sections().stream()
                .filter(section -> section.getDeletedAt() == null && section.isVisible())
                .map(GraphSection::getId).collect(Collectors.toSet());
        Map<UUID, UUID> parents = structure.parentOf().entrySet().stream()
                .filter(entry -> sections.containsKey(entry.getKey()))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        return new RoadmapRules(structure.roadmap().id(), nodes, sections,
                allNodes.stream().map(GraphNode::getId).collect(Collectors.toSet()),
                structure.sections().stream().map(GraphSection::getId).collect(Collectors.toSet()),
                RoadmapRules.visibleWithAncestors(visible, parents), parents);
    }

    private static OwnerRules nodeRules(GraphNode node) {
        requireVersion(node.getGateRulesVersion());
        return owner(node.getStoredRuleJson(), node.isStoredRule(), node.getPrerequisiteMode(),
                node.getRequirementIds());
    }

    private static OwnerRules sectionRules(GraphSection section) {
        requireVersion(section.getGateRulesVersion());
        return owner(section.getStoredRuleJson(), section.isStoredRule(), section.getPrerequisiteMode(),
                section.getRequirementIds());
    }

    private static void requireVersion(int version) {
        if (version != StoredRuleDocument.VERSION) {
            throw new IllegalStateException("Projected gate rules need a fresh copy");
        }
    }

    private static OwnerRules owner(String document, boolean stored,
                                    PrerequisiteMode mode, List<UUID> requirements) {
        RuleGroup tree = stored ? StoredRuleDocument.decode(document) : null;
        return new OwnerRules(tree, mode == null ? PrerequisiteMode.AND : mode,
                requirements == null ? List.of() : requirements);
    }
}
