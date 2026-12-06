package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.graph.model.GraphRoadmap;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.FlatRules;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.NodeData;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.RelationData;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.SectionData;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleGroup;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.edgeTo;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.node;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.nodeWithFlat;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.nodeWithRule;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.roadmap;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.section;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.sectionWithFlat;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.sectionWithRule;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.snapshot;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.subsection;
import static com.utn.tpi.roadmap.rules.RuleGroup.leaf;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Lo que tiene que quedar en Neo4j de un roadmap (T-18.2): se cuenta sobre el
 * mismo grafo que arma el mapper, así que mide lo que el proyector guarda.
 */
class GraphCountsTest {

    /** Mapper real de T-18.3. */
    private final RoadmapGraphMapper mapper = new RoadmapGraphMapper();

    /** Tema sin requisitos. */
    private final NodeData variables = node("Variables", 1);

    /** Tema que pide Variables con una regla plana. */
    private final NodeData loops = nodeWithRule("Bucles", 2,
            RuleGroup.ofLegacy(PrerequisiteMode.AND, List.of(variables.node().getId())));

    /** Tema con un árbol anidado: Variables y (Bucles o XP). */
    private final NodeData exam = nodeWithRule("Parcial", 3, new RuleGroup(PrerequisiteMode.AND, null,
            List.of(leaf(variables.node().getId()),
                    new RuleGroup(PrerequisiteMode.OR, 100L, List.of(leaf(loops.node().getId()))))));

    /** Unidad 1, con los tres temas. */
    private final SectionData basics = section("Fundamentos", 1, List.of(variables, loops, exam));

    /** Unidad 2, que pide la 1. */
    private final SectionData data = sectionWithRule("Datos", 2, List.of(node("Arreglos", 1)),
            RuleGroup.ofLegacy(PrerequisiteMode.AND, List.of(basics.section().getId())));

    private GraphRoadmap mapped(List<RelationData> relations) {
        return mapper.map(snapshot(roadmap(), List.of(basics, data), relations, Set.of(), Set.of()));
    }

    private static RelationData nodeRelation(NodeData source, NodeData target, RelationType type) {
        return new RelationData(UUID.randomUUID(), RelationElement.NODE, source.node().getId(),
                target.node().getId(), type, null, true);
    }

    @Nested
    class Expected {

        @Test
        void listsTheIdsOfEveryUnit() {
            GraphCounts counts = GraphCounts.expected(mapped(List.of()));

            assertThat(counts.sectionIds()).containsExactlyInAnyOrder(basics.section().getId(),
                    data.section().getId());
        }

        @Test
        void listsTheIdsOfEveryNodeOfEveryUnit() {
            GraphCounts counts = GraphCounts.expected(mapped(List.of()));

            assertThat(counts.nodeIds()).hasSize(4)
                    .contains(variables.node().getId(), loops.node().getId(), exam.node().getId());
        }

        @Test
        void countsOneGroupPerFlatRuleAndOnePerNestedGroup() {
            // Bucles: 1 grupo. Parcial: raíz + grupo OR = 2. Datos: 1 grupo.
            GraphCounts counts = GraphCounts.expected(mapped(List.of()));

            assertThat(counts.rules()).isEqualTo(4);
        }

        @Test
        void doesNotCountAnEmptyRule() {
            GraphRoadmap onlyFree = mapper.map(snapshot(roadmap(), List.of(section("Libre", 1,
                    List.of(node("Suelto", 1)))), List.of(), Set.of(), Set.of()));

            assertThat(GraphCounts.expected(onlyFree).rules()).isZero();
        }

        @Test
        void countsTheInformativeRelationsOfNodesAndUnits() {
            RelationData related = nodeRelation(variables, loops, RelationType.RELATED_TO);
            RelationData partOf = nodeRelation(loops, exam, RelationType.PART_OF);
            RelationData units = new RelationData(UUID.randomUUID(), RelationElement.SECTION,
                    basics.section().getId(), data.section().getId(), RelationType.RECOMMENDS, null, false);

            GraphCounts counts = GraphCounts.expected(mapped(List.of(related, partOf, units)));

            assertThat(counts.relations()).isEqualTo(3);
        }

        @Test
        void countsTheFlatPrerequisitesOfNodesAndUnits() {
            NodeData first = node("Variables", 1);
            NodeData second = nodeWithFlat("Bucles", 2, PrerequisiteMode.AND, RuleGroup.and(),
                    new FlatRules(false, List.of(first.node().getId()), List.of(edgeTo(first.node().getId()))));
            SectionData unit = section("Fundamentos", 1, List.of(first, second));
            SectionData next = sectionWithFlat("Datos", 2, List.of(), PrerequisiteMode.AND, RuleGroup.and(),
                    new FlatRules(false, List.of(unit.section().getId()), List.of(edgeTo(unit.section().getId()))));

            GraphCounts counts = GraphCounts.expected(mapper.map(snapshot(roadmap(), List.of(unit, next), List.of(),
                    Set.of(), Set.of())));

            assertThat(counts.flatPrerequisites()).isEqualTo(2);
        }

        @Test
        void listsTheUnitOfEveryNode() {
            GraphCounts counts = GraphCounts.expected(mapped(List.of()));

            assertThat(counts.memberships()).hasSize(4)
                    .contains(new GraphCounts.Membership(basics.section().getId(), variables.node().getId()),
                            new GraphCounts.Membership(data.section().getId(),
                                    data.nodes().get(0).node().getId()));
        }

        @Test
        void countsOneZoneLinkPerZoneOfAUnit() {
            SectionData unit = section("Condicionales", 1, List.of());
            SectionData forest = subsection("Bosque", 1, unit, List.of(node("If", 1)));
            SectionData cave = subsection("Cueva", 2, unit, List.of());

            GraphCounts counts = GraphCounts.expected(mapper.map(snapshot(roadmap(),
                    List.of(unit, forest, cave), List.of(), Set.of(), Set.of())));

            assertThat(counts.subsections()).isEqualTo(2);
            assertThat(GraphCounts.expected(mapped(List.of())).subsections()).isZero();
        }

        @Test
        void anEmptyRoadmapCountsNothing() {
            GraphCounts counts = GraphCounts.expected(mapper.map(snapshot(roadmap(), List.of(), List.of(),
                    Set.of(), Set.of())));

            assertThat(counts.sectionIds()).isEmpty();
            assertThat(counts.nodeIds()).isEmpty();
            assertThat(counts.rules()).isZero();
            assertThat(counts.relations()).isZero();
            assertThat(counts.flatPrerequisites()).isZero();
        }
    }

    @Nested
    class Comparison {

        private final UUID roadmapId = UUID.randomUUID();

        private final UUID unit = UUID.randomUUID();

        private final UUID topic = UUID.randomUUID();

        private final GraphCounts expected = new GraphCounts(Set.of(unit), Set.of(topic), 2, 1, 0, 0);

        @Test
        void sameCountsMatch() {
            RoadmapComparison comparison = new RoadmapComparison(roadmapId, expected,
                    new GraphCounts(Set.of(unit), Set.of(topic), 2, 1, 0, 0));

            assertThat(comparison.matches()).isTrue();
            assertThat(comparison.differences()).isEmpty();
        }

        @Test
        void namesAMissingNode() {
            RoadmapComparison comparison = new RoadmapComparison(roadmapId, expected,
                    new GraphCounts(Set.of(unit), Set.of(), 2, 1, 0, 0));

            assertThat(comparison.matches()).isFalse();
            assertThat(comparison.differences()).containsExactly("faltan nodos: " + topic);
        }

        @Test
        void namesAnExtraUnit() {
            UUID extra = UUID.randomUUID();
            RoadmapComparison comparison = new RoadmapComparison(roadmapId, expected,
                    new GraphCounts(Set.of(unit, extra), Set.of(topic), 2, 1, 0, 0));

            assertThat(comparison.differences()).containsExactly("sobran unidades: " + extra);
        }

        @Test
        void detectsADifferentIdWithTheSameCount() {
            UUID other = UUID.randomUUID();
            RoadmapComparison comparison = new RoadmapComparison(roadmapId, expected,
                    new GraphCounts(Set.of(unit), Set.of(other), 2, 1, 0, 0));

            assertThat(comparison.differences()).containsExactly("faltan nodos: " + topic,
                    "sobran nodos: " + other);
        }

        @Test
        void reportsRulesAndRelationsByCount() {
            RoadmapComparison comparison = new RoadmapComparison(roadmapId, expected,
                    new GraphCounts(Set.of(unit), Set.of(topic), 1, 3, 0, 0));

            assertThat(comparison.differences()).containsExactly("grupos de reglas: se esperaban 2 y hay 1",
                    "relaciones con tipo: se esperaban 1 y hay 3");
        }

        @Test
        void reportsTheFlatPrerequisitesByCount() {
            RoadmapComparison comparison = new RoadmapComparison(roadmapId,
                    new GraphCounts(Set.of(unit), Set.of(topic), 2, 1, 2, 0),
                    new GraphCounts(Set.of(unit), Set.of(topic), 2, 1, 1, 0));

            assertThat(comparison.differences()).containsExactly("aristas planas: se esperaban 2 y hay 1");
        }

        @Test
        void detectsANodeWhoseMembershipIsNotTheExpectedOne() {
            UUID otherUnit = UUID.randomUUID();
            GraphCounts expectedWithMembership = new GraphCounts(Set.of(unit, otherUnit), Set.of(topic), 2, 1, 0, 0,
                    Set.of(new GraphCounts.Membership(unit, topic)));
            GraphCounts actualWithOldMembership = new GraphCounts(Set.of(unit, otherUnit), Set.of(topic), 2, 1, 0, 0,
                    Set.of(new GraphCounts.Membership(otherUnit, topic)));

            RoadmapComparison comparison = new RoadmapComparison(roadmapId, expectedWithMembership,
                    actualWithOldMembership);

            assertThat(comparison.matches()).isFalse();
            assertThat(comparison.differences()).containsExactly(
                    "nodos fuera de su unidad: " + topic + "@" + unit,
                    "nodos en otra unidad: " + topic + "@" + otherUnit);
        }

        @Test
        void reportsAGraphWithoutItsZoneLinks() {
            RoadmapComparison comparison = new RoadmapComparison(roadmapId,
                    new GraphCounts(Set.of(unit), Set.of(topic), 2, 1, 0, 2),
                    new GraphCounts(Set.of(unit), Set.of(topic), 2, 1, 0, 0));

            assertThat(comparison.matches()).isFalse();
            assertThat(comparison.differences())
                    .containsExactly("zonas dentro de su unidad: se esperaban 2 y hay 0");
        }
    }
}
