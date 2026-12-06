package com.utn.tpi.roadmap.services.rulecache;

import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.StoredRuleDocument;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.read.Neo4jStructure;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** B4: projection mapping preserves the raw rule semantics used by the gate. */
class Neo4jRulesMapperTest {
    private final UUID roadmap = UUID.randomUUID();
    private final UUID cohort = UUID.randomUUID();

    @Test
    void anOlderProjectionCannotTurnMissingRawFieldsIntoEmptyRules() {
        GraphSection section = section();
        GraphNode legacy = node();
        legacy.setGateRulesVersion(0);
        Neo4jStructure graph = structure(List.of(section), Map.of(section.getId(), List.of(legacy)),
                Map.of(), Map.of());
        assertThatThrownBy(() -> Neo4jRulesMapper.from(graph))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("fresh copy");
    }

    @Test
    void keepsRawFlatRequirementsRatherThanTheCompiledProjectionTree() {
        GraphSection section = section();
        GraphNode node = node();
        UUID removedRequirement = UUID.randomUUID();
        node.setPrerequisiteMode(PrerequisiteMode.OR);
        node.setRequirementIds(List.of(removedRequirement));
        RuleGroup compiled = new RuleGroup(PrerequisiteMode.AND, null, List.of());
        RoadmapRules rules = Neo4jRulesMapper.from(structure(List.of(section),
                Map.of(section.getId(), List.of(node)), Map.of(node.getId(), compiled), Map.of()));

        OwnerRules owner = rules.node(node.getId()).orElseThrow();
        assertThat(owner.tree()).isEmpty();
        assertThat(owner.mode()).isEqualTo(PrerequisiteMode.OR);
        assertThat(owner.requirements()).containsExactly(removedRequirement);
    }

    @Test
    void keepsNestedMixedTreesAndTheirXpThresholdWithoutPruning() {
        GraphSection section = section();
        GraphNode node = node();
        node.setStoredRule(true);
        UUID deletedLeaf = UUID.randomUUID();
        RuleGroup tree = new RuleGroup(PrerequisiteMode.AND, 70L, List.of(
                new RuleLeaf(deletedLeaf, RuleElementType.NODE),
                new RuleGroup(PrerequisiteMode.OR, 20L,
                        List.of(new RuleLeaf(section.getId(), RuleElementType.SECTION)))));
        node.setStoredRuleJson(StoredRuleDocument.encode(tree));
        RoadmapRules rules = Neo4jRulesMapper.from(structure(List.of(section),
                Map.of(section.getId(), List.of(node)), Map.of(node.getId(), RuleGroup.and()), Map.of()));

        assertThat(rules.node(node.getId()).orElseThrow().tree()).contains(tree);
        assertThat(rules.node(node.getId()).orElseThrow().tree().orElseThrow().minXp()).isEqualTo(70L);
    }

    @Test
    void missingStoredTreeCannotBecomeAnUnrestrictedNode() {
        GraphSection section = section();
        GraphNode node = node();
        node.setStoredRule(true);
        Neo4jStructure graph = structure(List.of(section), Map.of(section.getId(), List.of(node)),
                Map.of(), Map.of());

        assertThatThrownBy(() -> Neo4jRulesMapper.from(graph))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("stored rule");
    }

    @Test
    void knowsDeletedPiecesButDoesNotExposeThemAsActiveRequirements() {
        GraphSection active = section();
        GraphSection deleted = section();
        deleted.setDeletedAt(Instant.parse("2026-10-01T00:00:00Z"));
        GraphNode node = node();
        node.setDeletedAt(Instant.parse("2026-10-01T00:00:00Z"));
        RoadmapRules rules = Neo4jRulesMapper.from(structure(List.of(active, deleted),
                Map.of(active.getId(), List.of(node)), Map.of(), Map.of()));

        assertThat(rules.ownerIds()).contains(active.getId(), deleted.getId(), node.getId());
        assertThat(rules.node(node.getId())).isEmpty();
        assertThat(rules.activeAmong(List.of(node.getId()))).contains(Set.of());
        assertThat(rules.countsAsRequirement(deleted.getId())).contains(false);
        assertThat(rules.countsAsRequirement(UUID.randomUUID())).isEmpty();
    }

    @Test
    void hiddenAncestorExcludesEveryNestedZoneRegardlessOfIterationOrder() {
        GraphSection root = section();
        root.setVisible(false);
        GraphSection middle = section();
        GraphSection leaf = section();
        RoadmapRules rules = Neo4jRulesMapper.from(structure(List.of(leaf, middle, root), Map.of(),
                Map.of(), Map.of(middle.getId(), root.getId(), leaf.getId(), middle.getId())));

        assertThat(rules.requirementSectionIds()).isEmpty();
        assertThat(rules.parentOf(leaf.getId())).contains(middle.getId());
    }

    @Test
    void missingOrDeletedParentDoesNotMakeAZoneVisible() {
        GraphSection zone = section();
        RoadmapRules rules = Neo4jRulesMapper.from(structure(List.of(zone), Map.of(), Map.of(),
                Map.of(zone.getId(), UUID.randomUUID())));
        assertThat(rules.countsAsRequirement(zone.getId())).contains(false);
    }

    @Test
    void activeVisibleAncestorsKeepTheirNestedZoneAsARequirement() {
        GraphSection root = section();
        GraphSection zone = section();
        RoadmapRules rules = Neo4jRulesMapper.from(structure(List.of(zone, root), Map.of(), Map.of(),
                Map.of(zone.getId(), root.getId())));
        assertThat(rules.requirementSectionIds()).containsExactlyInAnyOrder(root.getId(), zone.getId());
    }

    @Test
    void cyclicProjectionAncestryIsRejectedRatherThanUsedByTheGate() {
        GraphSection first = section();
        GraphSection second = section();
        Neo4jStructure graph = structure(List.of(first, second), Map.of(), Map.of(),
                Map.of(first.getId(), second.getId(), second.getId(), first.getId()));
        assertThatThrownBy(() -> Neo4jRulesMapper.from(graph)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void copiesRequirementListsSoLaterProjectionChangesCannotMutateTheSnapshot() {
        GraphSection section = section();
        GraphNode node = node();
        UUID requirement = UUID.randomUUID();
        node.getRequirementIds().add(requirement);
        RoadmapRules rules = Neo4jRulesMapper.from(structure(List.of(section),
                Map.of(section.getId(), List.of(node)), Map.of(), Map.of()));
        node.getRequirementIds().clear();
        assertThat(rules.node(node.getId()).orElseThrow().requirements()).containsExactly(requirement);
    }

    private Neo4jStructure structure(List<GraphSection> sections, Map<UUID, List<GraphNode>> nodes,
                                     Map<UUID, RuleGroup> trees, Map<UUID, UUID> parents) {
        return new Neo4jStructure(new Neo4jStructure.RoadmapData(roadmap, cohort, false, List.of()),
                sections, nodes, trees, List.of(), parents);
    }

    private static GraphSection section() {
        GraphSection section = new GraphSection();
        section.setGateRulesVersion(1);
        section.setId(UUID.randomUUID());
        return section;
    }

    private static GraphNode node() {
        GraphNode node = new GraphNode();
        node.setGateRulesVersion(1);
        node.setId(UUID.randomUUID());
        return node;
    }
}
