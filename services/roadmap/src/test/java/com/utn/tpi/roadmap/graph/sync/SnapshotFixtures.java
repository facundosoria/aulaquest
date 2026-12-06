package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.FlatEdge;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.FlatRules;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.NodeData;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.RelationData;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.RoadmapData;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.SectionData;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.Section;
import com.utn.tpi.roadmap.rules.RuleGroup;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Fotos de Postgres armadas a mano para los tests del mapeador (T-18.3),
 * siempre con ids nuevos.
 */
final class SnapshotFixtures {

    private SnapshotFixtures() {
    }

    static RoadmapData roadmap() {
        return new RoadmapData(UUID.randomUUID(), UUID.randomUUID(), true, "Principal", false, Instant.now());
    }

    static RoadmapSnapshot snapshot(RoadmapData roadmap, List<SectionData> sections, List<RelationData> relations,
                                    Set<RelationType> hidden, Set<UUID> deleted) {
        return new RoadmapSnapshot(roadmap, sections, relations, hidden, deleted);
    }

    static SectionData section(String name, int sortOrder, List<NodeData> nodes) {
        return sectionWithRule(name, sortOrder, nodes, RuleGroup.ofLegacy(PrerequisiteMode.AND, List.of()));
    }

    static SectionData sectionWithRule(String name, int sortOrder, List<NodeData> nodes, RuleGroup rule) {
        return sectionWithFlat(name, sortOrder, nodes, PrerequisiteMode.AND, rule, FlatRules.NONE);
    }

    static SectionData sectionWithFlat(String name, int sortOrder, List<NodeData> nodes, PrerequisiteMode mode,
                                       RuleGroup rule, FlatRules flat) {
        Section section = Section.builder()
                .id(UUID.randomUUID())
                .name(name)
                .sortOrder(sortOrder)
                .prerequisiteMode(mode)
                .nodes(nodes.stream().map(NodeData::node).toList())
                .build();
        return new SectionData(section, Instant.now(), rule, nodes, flat);
    }

    static NodeData node(String name, int sortOrder) {
        return nodeWithRule(name, sortOrder, RuleGroup.ofLegacy(PrerequisiteMode.AND, List.of()));
    }

    static NodeData nodeWithRule(String name, int sortOrder, RuleGroup rule) {
        return nodeWithFlat(name, sortOrder, PrerequisiteMode.AND, rule, FlatRules.NONE);
    }

    static NodeData nodeWithFlat(String name, int sortOrder, PrerequisiteMode mode, RuleGroup rule,
                                 FlatRules flat) {        Node node = Node.builder()
                .id(UUID.randomUUID())
                .type(NodeType.CONTENT)
                .name(name)
                .sortOrder(sortOrder)
                .mandatory(true)
                .livesPolicy(LivesPolicy.STANDARD)
                .prerequisiteMode(mode)
                .available(true)
                .positionX(10)
                .positionY(20)
                .build();
        return new NodeData(node, Instant.now(), rule, flat);
    }

    static SectionData sectionWithWindow(String name, int sortOrder, List<NodeData> nodes, Instant from,
                                         Instant until) {
        Section section = Section.builder()
                .id(UUID.randomUUID())
                .name(name)
                .sortOrder(sortOrder)
                .prerequisiteMode(PrerequisiteMode.AND)
                .availableFrom(from)
                .availableUntil(until)
                .nodes(nodes.stream().map(NodeData::node).toList())
                .build();
        return new SectionData(section, Instant.now(),
                RuleGroup.ofLegacy(PrerequisiteMode.AND, List.of()), nodes);
    }

    static SectionData subsection(String name, int sortOrder, SectionData parent, List<NodeData> nodes) {
        Section section = Section.builder()
                .id(UUID.randomUUID())
                .parentSectionId(parent.section().getId())
                .name(name)
                .sortOrder(sortOrder)
                .prerequisiteMode(PrerequisiteMode.AND)
                .nodes(nodes.stream().map(NodeData::node).toList())
                .build();
        return new SectionData(section, Instant.now(),
                RuleGroup.ofLegacy(PrerequisiteMode.AND, List.of()), nodes);
    }

    static NodeData configuredNode(String name, int sortOrder, Instant from, Instant until,
                                   Integer retries, Integer limitMinutes) {
        Node node = Node.builder()
                .id(UUID.randomUUID())
                .type(NodeType.PRACTICAL_CHALLENGE)
                .name(name)
                .sortOrder(sortOrder)
                .mandatory(false)
                .livesPolicy(LivesPolicy.STANDARD)
                .prerequisiteMode(PrerequisiteMode.AND)
                .available(true)
                .availableFrom(from)
                .availableUntil(until)
                .allowedRetries(retries)
                .timeLimitMinutes(limitMinutes)
                .allowedItemEffects("ABSORB_FAILURE")
                .usesAi(true)
                .build();
        return new NodeData(node, Instant.now(), RuleGroup.ofLegacy(PrerequisiteMode.AND, List.of()));
    }

    static FlatEdge edgeTo(UUID targetId) {
        return new FlatEdge(UUID.randomUUID(), targetId, Instant.now());
    }
}
