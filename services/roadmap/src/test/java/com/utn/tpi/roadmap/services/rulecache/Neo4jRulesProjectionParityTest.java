package com.utn.tpi.roadmap.services.rulecache;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.graph.read.Neo4jStructureLoader;
import com.utn.tpi.roadmap.graph.sync.RoadmapProjector;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import com.utn.tpi.roadmap.support.Neo4jSpringTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Actual projector/driver/mapper parity; requires Docker and reports an explicit skip otherwise. */
class Neo4jRulesProjectionParityTest extends Neo4jSpringTest {
    @Autowired private RoadmapRepository roadmaps;
    @Autowired private SectionRepository sections;
    @Autowired private NodeRepository nodes;
    @Autowired private NodePrerequisiteRepository prerequisites;
    @Autowired private RuleTreeStore trees;
    @Autowired private RoadmapProjector projector;
    @Autowired private Neo4jStructureLoader structureLoader;
    @Autowired private RoadmapRulesLoader postgres;
    @Autowired private PlatformTransactionManager transactions;

    @Test
    void rawFlatStoredTreeDeletionAndHiddenAncestryMatchPostgresAfterProjection() {
        UUID cohort = UUID.randomUUID();
        RoadmapEntity map = new RoadmapEntity();
        map.setCourseCohortId(cohort);
        RoadmapEntity savedMap = roadmaps.saveAndFlush(map);
        SectionEntity root = section(savedMap, null, "Hidden root", false);
        SectionEntity zone = section(savedMap, root, "Nested zone", true);
        NodeEntity removed = node(zone, "Removed");
        NodeEntity flat = node(zone, "Flat");
        NodeEntity stored = node(zone, "Stored");
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(flat.getId());
        edge.setPrerequisiteNodeId(removed.getId());
        prerequisites.saveAndFlush(edge);
        trees.replace(stored.getId(), RuleOwnerType.NODE, cohort,
                new RuleGroup(PrerequisiteMode.OR, 80L, List.of(
                        new RuleLeaf(flat.getId(), RuleElementType.NODE),
                        new RuleLeaf(removed.getId(), RuleElementType.NODE))));
        removed.softDelete();
        nodes.saveAndFlush(removed);
        projector.project(savedMap.getId());

        TransactionTemplate read = new TransactionTemplate(transactions);
        read.setReadOnly(true);
        read.executeWithoutResult(status -> {
            RoadmapRules projected = Neo4jRulesMapper.from(structureLoader.load(savedMap.getId()).orElseThrow());
            RoadmapRules expected = postgres.load(savedMap.getId());
            assertThat(projected.nodes()).isEqualTo(expected.nodes());
            assertThat(projected.sections()).isEqualTo(expected.sections());
            assertThat(projected.sectionParents()).isEqualTo(expected.sectionParents());
            // A piece deleted before the first projection need not have a Neo4j node.
            // Unknown IDs deliberately use the existing Postgres fallback.
            assertThat(projected.knownNodeIds()).isSubsetOf(expected.knownNodeIds());
            assertThat(projected.requirementSectionIds()).isEmpty();
            assertThat(projected.node(flat.getId()).orElseThrow().requirements()).containsExactly(removed.getId());
            assertThat(projected.node(stored.getId()).orElseThrow().tree()).isPresent();
        });
    }

    @Test
    void changingBackToFlatRulesClearsTheOriginalStoredDocumentOnReprojection() {
        UUID cohort = UUID.randomUUID();
        RoadmapEntity map = new RoadmapEntity();
        map.setCourseCohortId(cohort);
        RoadmapEntity saved = roadmaps.saveAndFlush(map);
        SectionEntity unit = section(saved, null, "Reprojection", true);
        NodeEntity target = node(unit, "Rule owner");
        trees.replace(target.getId(), RuleOwnerType.NODE, cohort,
                RuleGroup.and(RuleGroup.leaf(UUID.randomUUID())));
        projector.project(saved.getId());
        TransactionTemplate read = new TransactionTemplate(transactions);
        read.setReadOnly(true);
        read.executeWithoutResult(status -> assertThat(Neo4jRulesMapper.from(
                structureLoader.load(saved.getId()).orElseThrow()).node(target.getId()).orElseThrow().tree()).isPresent());

        trees.clear(target.getId(), RuleOwnerType.NODE);
        projector.project(saved.getId());
        read.executeWithoutResult(status -> {
            var graph = structureLoader.load(saved.getId()).orElseThrow();
            var owner = graph.nodesBySection().get(unit.getId()).stream()
                    .filter(candidate -> candidate.getId().equals(target.getId())).findFirst().orElseThrow();
            assertThat(owner.isStoredRule()).isFalse();
            assertThat(owner.getStoredRuleJson()).isNull();
            assertThat(Neo4jRulesMapper.from(graph).node(target.getId()).orElseThrow().tree()).isEmpty();
        });
    }

    private SectionEntity section(RoadmapEntity roadmap, SectionEntity parent, String name, boolean visible) {
        SectionEntity unit = new SectionEntity();
        unit.setRoadmap(roadmap);
        unit.setParentSection(parent);
        unit.setName(name);
        unit.setVisible(visible);
        return sections.saveAndFlush(unit);
    }

    private NodeEntity node(SectionEntity section, String name) {
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setName(name);
        node.setType(NodeType.CONTENT);
        return nodes.saveAndFlush(node);
    }
}
