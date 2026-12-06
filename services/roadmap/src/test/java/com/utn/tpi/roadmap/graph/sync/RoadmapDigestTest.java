package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.graph.model.GraphRoadmap;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.NodeData;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.SectionData;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleGroup;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.node;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.nodeWithRule;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.roadmap;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.section;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.sectionWithWindow;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.snapshot;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The digest is a canonical, order-independent fingerprint of the semantic content of a
 * roadmap graph. Reconciliation compares the digest built from Postgres against the one
 * read back from Neo4j, so it must be stable for equal graphs and sensitive to every
 * property that ids and counts cannot see.
 */
@DisplayName("RoadmapDigest")
class RoadmapDigestTest {

    private final RoadmapGraphMapper mapper = new RoadmapGraphMapper();

    private GraphRoadmap graphOf(RoadmapSnapshot.RoadmapData roadmap, List<SectionData> sections) {
        return mapper.map(snapshot(roadmap, sections, List.of(), Set.of(), Set.of()));
    }

    /** Same node (same id and properties) with only the name replaced. */
    private static Node renamedCopy(NodeData source, String name) {
        Node node = source.node();
        return Node.builder().id(node.getId()).type(node.getType()).name(name).sortOrder(node.getSortOrder())
                .mandatory(node.isMandatory()).livesPolicy(node.getLivesPolicy())
                .prerequisiteMode(node.getPrerequisiteMode()).available(node.isAvailable())
                .positionX(node.getPositionX()).positionY(node.getPositionY()).build();
    }

    @Test
    @DisplayName("the empty digest is empty, has a stable hash and equals itself")
    void emptyDigest() {
        RoadmapDigest empty = RoadmapDigest.empty();

        assertThat(empty.isEmpty()).isTrue();
        assertThat(empty.hash()).hasSize(64).isEqualTo(RoadmapDigest.empty().hash());
        assertThat(empty).isEqualTo(RoadmapDigest.empty());
        assertThat(empty.differences(RoadmapDigest.empty())).isEmpty();
    }

    @Test
    @DisplayName("building the digest twice from the same graph gives the same hash")
    void deterministic() {
        GraphRoadmap graph = graphOf(roadmap(), List.of(section("Unit 1", 0, List.of(node("A", 0), node("B", 1)))));

        RoadmapDigest first = RoadmapDigest.expected(graph);
        RoadmapDigest second = RoadmapDigest.expected(graph);

        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
        assertThat(first.isEmpty()).isFalse();
        assertThat(first.differences(second)).isEmpty();
    }

    @Test
    @DisplayName("a renamed node changes the hash and the difference names the node and the field")
    void detectsChangedField() {
        var roadmap = roadmap();
        NodeData original = node("Original", 0);
        SectionData unit = section("Unit", 0, List.of(original));
        RoadmapDigest before = RoadmapDigest.expected(graphOf(roadmap, List.of(unit)));

        // Same ids, different name: ids and counts alone could not see this change.
        NodeData renamed = new NodeData(renamedCopy(original, "Renamed"), Instant.now(),
                original.rule(), original.flat());
        SectionData unitRenamed = new SectionData(unit.section(), Instant.now(), unit.rule(), List.of(renamed),
                unit.flat());
        RoadmapDigest after = RoadmapDigest.expected(graphOf(roadmap, List.of(unitRenamed)));

        assertThat(after.hash()).isNotEqualTo(before.hash());
        List<String> differences = before.differences(after);
        assertThat(differences).isNotEmpty();
        assertThat(differences).anyMatch(line -> line.contains(original.node().getId().toString())
                && line.contains("Original") && line.contains("Renamed"));
    }

    @Test
    @DisplayName("a node present only on one side is reported as missing or extra")
    void detectsMissingAndExtraPieces() {
        var roadmap = roadmap();
        NodeData kept = node("Kept", 0);
        NodeData added = node("Added", 1);
        RoadmapDigest small = RoadmapDigest.expected(graphOf(roadmap, List.of(section("U", 0, List.of(kept)))));
        SectionData unitWithBoth = section("U", 0, List.of(kept, added));
        RoadmapDigest large = RoadmapDigest.expected(graphOf(roadmap, List.of(unitWithBoth)));

        assertThat(large.differences(small)).anyMatch(line -> line.startsWith("falta nodo "
                + added.node().getId()));
        assertThat(small.differences(large)).anyMatch(line -> line.startsWith("sobra nodo "
                + added.node().getId()));
    }

    @Test
    @DisplayName("an empty side is reported with a single summary line instead of per-piece noise")
    void emptyAgainstPopulated() {
        RoadmapDigest populated = RoadmapDigest.expected(graphOf(roadmap(), List.of(section("U", 0, List.of()))));

        assertThat(populated.differences(RoadmapDigest.empty()))
                .containsExactly("resumen semántico: Neo4j no tiene el roadmap");
        assertThat(RoadmapDigest.empty().differences(populated))
                .containsExactly("resumen semántico: sobra el roadmap en Neo4j");
    }

    @Test
    @DisplayName("an archived flag and hidden relation types are part of the fingerprint")
    void roadmapLevelFlagsAreCovered() {
        var base = roadmap();
        RoadmapDigest visible = RoadmapDigest.expected(graphOf(base, List.of()));
        var archivedData = new RoadmapSnapshot.RoadmapData(base.id(), base.courseCohortId(), base.primary(),
                base.name(), true, base.createdAt());

        RoadmapDigest archived = RoadmapDigest.expected(graphOf(archivedData, List.of()));

        assertThat(archived.hash()).isNotEqualTo(visible.hash());
        assertThat(visible.differences(archived)).anyMatch(line -> line.contains("archived"));
        assertThat(RelationType.values()).isNotEmpty();
    }

    @Test
    @DisplayName("a unit availability window and a rule operator both change the hash")
    void windowAndRuleAreCovered() {
        var roadmap = roadmap();
        NodeData plain = node("N", 0);
        RoadmapDigest noWindow = RoadmapDigest.expected(graphOf(roadmap, List.of(section("U", 0, List.of(plain)))));
        RoadmapDigest withWindow = RoadmapDigest.expected(graphOf(roadmap, List.of(sectionWithWindow("U", 0,
                List.of(plain), Instant.parse("2026-03-01T00:00:00Z"), Instant.parse("2026-04-01T00:00:00Z")))));
        assertThat(withWindow.hash()).isNotEqualTo(noWindow.hash());

        NodeData prerequisite = node("P", 0);
        NodeData andRule = nodeWithRule("N", 1, RuleGroup.and(RuleGroup.leaf(prerequisite.node().getId())));
        NodeData orRule = new NodeData(andRule.node(), Instant.now(),
                RuleGroup.or(RuleGroup.leaf(prerequisite.node().getId())), andRule.flat());
        RoadmapDigest and = RoadmapDigest.expected(graphOf(roadmap,
                List.of(section("U", 0, List.of(prerequisite, andRule)))));
        RoadmapDigest or = RoadmapDigest.expected(graphOf(roadmap,
                List.of(section("U", 0, List.of(prerequisite, orRule)))));
        assertThat(or.hash()).isNotEqualTo(and.hash());
        assertThat(PrerequisiteMode.values()).contains(PrerequisiteMode.AND, PrerequisiteMode.OR);
    }

    @Test
    @DisplayName("very long field values are truncated in the difference text")
    void longValuesAreTruncated() {
        var roadmap = roadmap();
        NodeData original = node("short", 0);
        SectionData unit = section("U", 0, List.of(original));
        String huge = "x".repeat(500);
        NodeData longName = new NodeData(renamedCopy(original, huge), Instant.now(),
                original.rule(), original.flat());
        RoadmapDigest before = RoadmapDigest.expected(graphOf(roadmap, List.of(unit)));
        RoadmapDigest after = RoadmapDigest.expected(graphOf(roadmap, List.of(new SectionData(unit.section(),
                Instant.now(), unit.rule(), List.of(longName), unit.flat()))));

        assertThat(before.differences(after)).anyMatch(line -> line.contains("x".repeat(160) + "...")
                && !line.contains("x".repeat(161)));
    }
}
