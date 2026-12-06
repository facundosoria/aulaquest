package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphRoadmap;
import com.utn.tpi.roadmap.graph.model.GraphRule;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.FlatEdge;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.FlatRules;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.RelationData;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.configuredNode;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.edgeTo;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.node;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.nodeWithFlat;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.nodeWithRule;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.roadmap;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.section;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.sectionWithFlat;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.sectionWithRule;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.sectionWithWindow;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.subsection;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.snapshot;
import static com.utn.tpi.roadmap.rules.RuleGroup.leaf;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * T-18.3: la foto de Postgres de un roadmap se convierte en el modelo de Neo4j
 * con los mismos ids, la misma regla que evalúa el gate y las relaciones con
 * tipo. Sin base de datos.
 */
@DisplayName("RoadmapGraphMapper")
class RoadmapGraphMapperTest {

    private final RoadmapGraphMapper mapper = new RoadmapGraphMapper();

    @Nested
    @DisplayName("roadmap, unidades y nodos")
    class Pieces {

        @Test
        void copiesTheRoadmapWithItsHiddenTypesInCatalogOrder() {
            RoadmapSnapshot snapshot = snapshot(roadmap(), List.of(), List.of(),
                    Set.of(RelationType.PART_OF, RelationType.REQUIRES), Set.of());

            GraphRoadmap graph = mapper.map(snapshot);

            assertThat(graph.getId()).isEqualTo(snapshot.roadmap().id());
            assertThat(graph.getCourseCohortId()).isEqualTo(snapshot.roadmap().courseCohortId());
            assertThat(graph.isPrimary()).isTrue();
            assertThat(graph.getHiddenRelationTypes()).containsExactly(RelationType.REQUIRES, RelationType.PART_OF);
        }

        @Test
        void keepsEveryUnitAndNodeWithTheSameIdsAndFields() {
            var variables = node("Variables", 1);
            var unit = section("Fundamentos", 1, List.of(variables));

            GraphRoadmap graph = mapper.map(snapshot(roadmap(), List.of(unit), List.of(), Set.of(), Set.of()));

            GraphSection section = graph.getSections().get(0);
            GraphNode node = section.getNodes().get(0);
            assertThat(section.getId()).isEqualTo(unit.section().getId());
            assertThat(section.getName()).isEqualTo("Fundamentos");
            assertThat(section.isVisible()).isTrue();
            assertThat(node.getId()).isEqualTo(variables.node().getId());
            assertThat(node.getName()).isEqualTo("Variables");
            assertThat(node.getX()).isEqualTo(10);
            assertThat(node.getY()).isEqualTo(20);
            assertThat(node.isChallengeUnavailable()).isFalse();
            assertThat(node.isChallengePublished()).isTrue();
        }

        @Test
        void copiesTheAvailabilityWindowsAndTheChallengeConfiguration() {
            Instant from = Instant.parse("2026-03-01T00:00:00Z");
            Instant until = Instant.parse("2026-06-30T23:59:59Z");
            var practice = configuredNode("Práctica", 1, from, until, 3, 45);
            var unit = sectionWithWindow("Fundamentos", 1, List.of(practice), from, until);

            GraphRoadmap graph = mapper.map(snapshot(roadmap(), List.of(unit), List.of(), Set.of(), Set.of()));

            GraphSection section = graph.getSections().get(0);
            GraphNode node = section.getNodes().get(0);
            assertThat(section.getAvailableFrom()).isEqualTo(from);
            assertThat(section.getAvailableUntil()).isEqualTo(until);
            assertThat(node.getAvailableFrom()).isEqualTo(from);
            assertThat(node.getAvailableUntil()).isEqualTo(until);
            assertThat(node.getAllowedRetries()).isEqualTo(3);
            assertThat(node.getTimeLimitMinutes()).isEqualTo(45);
            assertThat(node.getAllowedItemEffects()).isEqualTo("ABSORB_FAILURE");
            assertThat(node.getUsesAi()).isTrue();
        }

        @Test
        void leavesWithoutUnlockRuleAPieceThatRequiresNothing() {            var unit = section("Fundamentos", 1, List.of(node("Variables", 1)));

            GraphRoadmap graph = mapper.map(snapshot(roadmap(), List.of(unit), List.of(), Set.of(), Set.of()));

            assertThat(graph.getSections().get(0).getUnlockedBy()).isNull();
            assertThat(graph.getSections().get(0).getNodes().get(0).getUnlockedBy()).isNull();
        }

        @Test
        void hangsAZoneFromItsUnitAndStillFromTheRoadmap() {
            var unit = section("Condicionales", 1, List.of());
            var zone = subsection("Bosque de práctica", 1, unit, List.of(node("If", 1)));

            GraphRoadmap graph = mapper.map(snapshot(roadmap(), List.of(unit, zone), List.of(), Set.of(), Set.of()));

            GraphSection parent = graph.getSections().get(0);
            assertThat(parent.getSubsections()).containsExactly(graph.getSections().get(1));
            assertThat(graph.getSections()).extracting(GraphSection::getId)
                    .containsExactly(unit.section().getId(), zone.section().getId());
            assertThat(graph.getSections().get(1).getSubsections()).isEmpty();
        }
    }

    @Nested
    @DisplayName("reglas")
    class Rules {

        @Test
        void turnsAFlatAndListIntoOneRuleWhoseOperandsAreTheSameNodeObjects() {
            var variables = node("Variables", 1);
            var types = node("Tipos", 2);
            var loops = nodeWithRule("Bucles", 3,
                    RuleGroup.ofLegacy(PrerequisiteMode.AND, List.of(variables.node().getId(), types.node().getId())));
            var unit = section("Fundamentos", 1, List.of(variables, types, loops));

            GraphRoadmap graph = mapper.map(snapshot(roadmap(), List.of(unit), List.of(), Set.of(), Set.of()));

            List<GraphNode> nodes = graph.getSections().get(0).getNodes();
            GraphRule rule = nodes.get(2).getUnlockedBy();
            assertThat(rule.getOp()).isEqualTo(PrerequisiteMode.AND);
            assertThat(rule.getNodeOperands()).extracting(operand -> operand.getTarget())
                    .containsExactly(nodes.get(0), nodes.get(1));
        }

        @Test
        void keepsANestedGroupAsAGroupOperand() {
            var a = node("A", 1);
            var b = node("B", 2);
            var c = node("C", 3);
            RuleGroup tree = RuleGroup.and(leaf(a.node().getId()),
                    RuleGroup.or(leaf(b.node().getId()), leaf(c.node().getId())));
            var exam = nodeWithRule("Parcial", 4, tree);

            GraphRoadmap graph = mapper.map(snapshot(roadmap(),
                    List.of(section("Unidad", 1, List.of(a, b, c, exam))), List.of(), Set.of(), Set.of()));

            GraphRule root = graph.getSections().get(0).getNodes().get(3).getUnlockedBy();
            assertThat(root.getNodeOperands()).hasSize(1);
            assertThat(root.getGroupOperands()).singleElement().satisfies(group -> {
                assertThat(group.getTarget().getOp()).isEqualTo(PrerequisiteMode.OR);
                assertThat(group.getTarget().getNodeOperands()).hasSize(2);
            });
        }

        @Test
        void keepsAMinimumXpRuleEvenWithoutOperands() {
            var exam = nodeWithRule("Parcial", 1, RuleGroup.and().withMinXp(300L));

            GraphRoadmap graph = mapper.map(snapshot(roadmap(),
                    List.of(section("Unidad", 1, List.of(exam))), List.of(), Set.of(), Set.of()));

            GraphRule rule = graph.getSections().get(0).getNodes().get(0).getUnlockedBy();
            assertThat(rule.getMinXp()).isEqualTo(300L);
            assertThat(rule.getNodeOperands()).isEmpty();
        }

        @Test
        void pointsAUnitRuleToOtherUnits() {
            var first = section("Fundamentos", 1, List.of());
            var second = sectionWithRule("Estructuras", 2, List.of(),
                    RuleGroup.ofLegacy(PrerequisiteMode.AND, List.of(first.section().getId())));

            GraphRoadmap graph = mapper.map(snapshot(roadmap(), List.of(first, second), List.of(), Set.of(), Set.of()));

            GraphRule rule = graph.getSections().get(1).getUnlockedBy();
            assertThat(rule.getSectionOperands()).singleElement()
                    .satisfies(operand -> assertThat(operand.getTarget()).isSameAs(graph.getSections().get(0)));
        }

        @Test
        void pointsACrossTypeLeafToTheSectionItNames() {
            var variables = node("Variables", 1);
            var unit = section("Fundamentos", 1, List.of(variables));
            var exam = nodeWithRule("Parcial", 2,
                    RuleGroup.and(new RuleLeaf(unit.section().getId(), RuleElementType.SECTION)));

            GraphRoadmap graph = mapper.map(snapshot(roadmap(),
                    List.of(unit, section("Estructuras", 2, List.of(exam))), List.of(), Set.of(), Set.of()));

            GraphRule rule = graph.getSections().get(1).getNodes().get(0).getUnlockedBy();
            assertThat(rule.getNodeOperands()).isEmpty();
            assertThat(rule.getSectionOperands()).singleElement().satisfies(operand -> {
                assertThat(operand.getTarget()).isSameAs(graph.getSections().get(0));
                assertThat(operand.getElementType()).isEqualTo(RuleElementType.SECTION);
            });
        }

        @Test
        void pointsACrossTypeLeafOfAUnitToTheNodeItNames() {
            var variables = node("Variables", 1);
            var structures = sectionWithRule("Estructuras", 2, List.of(),
                    RuleGroup.and(new RuleLeaf(variables.node().getId(), RuleElementType.NODE)));

            GraphRoadmap graph = mapper.map(snapshot(roadmap(),
                    List.of(section("Fundamentos", 1, List.of(variables)), structures), List.of(), Set.of(),
                    Set.of()));

            GraphRule rule = graph.getSections().get(1).getUnlockedBy();
            assertThat(rule.getSectionOperands()).isEmpty();
            assertThat(rule.getNodeOperands()).singleElement().satisfies(operand -> {
                assertThat(operand.getTarget()).isSameAs(graph.getSections().get(0).getNodes().get(0));
                assertThat(operand.getElementType()).isEqualTo(RuleElementType.NODE);
            });
        }

        @Test
        void keepsLegacyLeavesWithoutAnElementType() {
            var variables = node("Variables", 1);
            var loops = nodeWithRule("Bucles", 2,
                    RuleGroup.ofLegacy(PrerequisiteMode.AND, List.of(variables.node().getId())));

            GraphRoadmap graph = mapper.map(snapshot(roadmap(),
                    List.of(section("Unidad", 1, List.of(variables, loops))), List.of(), Set.of(), Set.of()));

            assertThat(graph.getSections().get(0).getNodes().get(1).getUnlockedBy().getNodeOperands())
                    .singleElement().satisfies(operand -> assertThat(operand.getElementType()).isNull());
        }

        @Test
        void dropsALeafThatPointsToAPieceNoLongerInTheRoadmap() {
            var loops = nodeWithRule("Bucles", 1,
                    RuleGroup.ofLegacy(PrerequisiteMode.AND, List.of(UUID.randomUUID())));

            GraphRoadmap graph = mapper.map(snapshot(roadmap(),
                    List.of(section("Unidad", 1, List.of(loops))), List.of(), Set.of(), Set.of()));

            assertThat(graph.getSections().get(0).getNodes().get(0).getUnlockedBy().getNodeOperands()).isEmpty();
        }

        @Test
        void derivesTheSameRuleIdsEveryTimeSoAProjectionDoesNotDuplicate() {
            var variables = node("Variables", 1);
            var loops = nodeWithRule("Bucles", 2,
                    RuleGroup.ofLegacy(PrerequisiteMode.OR, List.of(variables.node().getId())));
            RoadmapSnapshot snapshot = snapshot(roadmap(), List.of(section("Unidad", 1, List.of(variables, loops))),
                    List.of(), Set.of(), Set.of());

            GraphRule first = mapper.map(snapshot).getSections().get(0).getNodes().get(1).getUnlockedBy();
            GraphRule second = mapper.map(snapshot).getSections().get(0).getNodes().get(1).getUnlockedBy();

            assertThat(second.getId()).isEqualTo(first.getId());
            assertThat(second.getNodeOperands().get(0).getId()).isEqualTo(first.getNodeOperands().get(0).getId());
            assertThat(RoadmapGraphMapper.derivedId(loops.node().getId(), "rule")).isEqualTo(first.getId());
        }
    }

    @Nested
    @DisplayName("relaciones con tipo")
    class Relations {

        @Test
        void addsANodeRelationToTheListOfItsTypeWithLabelAndVisibility() {
            var variables = node("Variables", 1);
            var loops = node("Bucles", 2);
            RelationData related = new RelationData(UUID.randomUUID(), RelationElement.NODE, variables.node().getId(),
                    loops.node().getId(), RelationType.RELATED_TO, "Ver también", false);

            GraphRoadmap graph = mapper.map(snapshot(roadmap(),
                    List.of(section("Unidad", 1, List.of(variables, loops))), List.of(related), Set.of(), Set.of()));

            GraphNode source = graph.getSections().get(0).getNodes().get(0);
            assertThat(source.getRelatedTo()).singleElement().satisfies(edge -> {
                assertThat(edge.getId()).isEqualTo(related.id());
                assertThat(edge.getTarget()).isSameAs(graph.getSections().get(0).getNodes().get(1));
                assertThat(edge.getLabel()).isEqualTo("Ver también");
                assertThat(edge.isVisible()).isFalse();
            });
            assertThat(source.getRecommends()).isEmpty();
        }

        @Test
        void addsASectionRelation() {
            var first = section("Fundamentos", 1, List.of());
            var second = section("Estructuras", 2, List.of());
            RelationData partOf = new RelationData(UUID.randomUUID(), RelationElement.SECTION,
                    first.section().getId(), second.section().getId(), RelationType.PART_OF, null, true);

            GraphRoadmap graph = mapper.map(snapshot(roadmap(), List.of(first, second), List.of(partOf),
                    Set.of(), Set.of()));

            assertThat(graph.getSections().get(0).getPartOf()).singleElement()
                    .satisfies(edge -> assertThat(edge.getTarget()).isSameAs(graph.getSections().get(1)));
        }

        @Test
        void skipsARelationWhoseTargetIsNotInTheRoadmap() {
            var variables = node("Variables", 1);
            RelationData dangling = new RelationData(UUID.randomUUID(), RelationElement.NODE,
                    variables.node().getId(), UUID.randomUUID(), RelationType.BELONGS_TO, null, true);

            GraphRoadmap graph = mapper.map(snapshot(roadmap(),
                    List.of(section("Unidad", 1, List.of(variables))), List.of(dangling), Set.of(), Set.of()));

            assertThat(graph.getSections().get(0).getNodes().get(0).getBelongsTo()).isEmpty();
        }
    }

    @Nested
    @DisplayName("forma plana de las reglas (T-18.6)")
    class FlatForm {

        @Test
        void copiesTheFlatModeEvenWhenTheStoredTreeUsesAnotherOperator() {
            var variables = node("Variables", 1);
            RuleGroup tree = RuleGroup.and(leaf(variables.node().getId()));
            var loops = nodeWithFlat("Bucles", 2, PrerequisiteMode.OR, tree,
                    new FlatRules(true, List.of(), List.of()));

            GraphNode node = mapper.map(snapshot(roadmap(), List.of(section("Unidad", 1, List.of(variables, loops))),
                    List.of(), Set.of(), Set.of())).getSections().get(0).getNodes().get(1);

            assertThat(node.getPrerequisiteMode()).isEqualTo(PrerequisiteMode.OR);
            assertThat(node.getUnlockedBy().getOp()).isEqualTo(PrerequisiteMode.AND);
            assertThat(node.isStoredRule()).isTrue();
        }

        @Test
        void aNodeWithoutModeIsCopiedAsAnd() {
            var variables = nodeWithFlat("Variables", 1, null, RuleGroup.and(), FlatRules.NONE);

            GraphNode node = mapper.map(snapshot(roadmap(), List.of(section("Unidad", 1, List.of(variables))),
                    List.of(), Set.of(), Set.of())).getSections().get(0).getNodes().get(0);

            assertThat(node.getPrerequisiteMode()).isEqualTo(PrerequisiteMode.AND);
            assertThat(node.isStoredRule()).isFalse();
        }

        @Test
        void keepsTheRawListWithARemovedRequirementButOnlyLinksTheActiveOne() {
            var variables = node("Variables", 1);
            UUID removed = UUID.randomUUID();
            FlatEdge toVariables = edgeTo(variables.node().getId());
            var loops = nodeWithFlat("Bucles", 2, PrerequisiteMode.AND,
                    RuleGroup.ofLegacy(PrerequisiteMode.AND, List.of(variables.node().getId())),
                    new FlatRules(false, List.of(variables.node().getId(), removed), List.of(toVariables)));

            List<GraphNode> nodes = mapper.map(snapshot(roadmap(),
                    List.of(section("Unidad", 1, List.of(variables, loops))), List.of(), Set.of(), Set.of()))
                    .getSections().get(0).getNodes();

            assertThat(nodes.get(1).getRequirementIds()).containsExactly(variables.node().getId(), removed);
            assertThat(nodes.get(1).getFlatPrerequisites()).singleElement().satisfies(edge -> {
                assertThat(edge.getId()).isEqualTo(toVariables.id());
                assertThat(edge.getCreatedAt()).isEqualTo(toVariables.createdAt());
                assertThat(edge.getTarget()).isSameAs(nodes.get(0));
            });
        }

        @Test
        void skipsAFlatEdgeWhoseTargetIsNotInTheRoadmap() {
            var loops = nodeWithFlat("Bucles", 1, PrerequisiteMode.AND, RuleGroup.and(),
                    new FlatRules(false, List.of(), List.of(edgeTo(UUID.randomUUID()))));

            GraphNode node = mapper.map(snapshot(roadmap(), List.of(section("Unidad", 1, List.of(loops))),
                    List.of(), Set.of(), Set.of())).getSections().get(0).getNodes().get(0);

            assertThat(node.getFlatPrerequisites()).isEmpty();
        }

        @Test
        void linksAUnitToTheUnitItRequires() {
            var first = section("Fundamentos", 1, List.of());
            FlatEdge toFirst = edgeTo(first.section().getId());
            var second = sectionWithFlat("Estructuras", 2, List.of(), PrerequisiteMode.OR,
                    RuleGroup.ofLegacy(PrerequisiteMode.OR, List.of(first.section().getId())),
                    new FlatRules(false, List.of(first.section().getId()), List.of(toFirst)));

            List<GraphSection> sections = mapper.map(snapshot(roadmap(), List.of(first, second), List.of(),
                    Set.of(), Set.of())).getSections();

            assertThat(sections.get(1).getPrerequisiteMode()).isEqualTo(PrerequisiteMode.OR);
            assertThat(sections.get(1).getRequirementIds()).containsExactly(first.section().getId());
            assertThat(sections.get(1).getFlatPrerequisites()).singleElement()
                    .satisfies(edge -> assertThat(edge.getTarget()).isSameAs(sections.get(0)));
        }

        @Test
        void numbersEachOperandWithItsPlaceInTheGroup() {
            var a = node("A", 1);
            var b = node("B", 2);
            var c = node("C", 3);
            var d = node("D", 4);
            RuleGroup tree = RuleGroup.and(leaf(a.node().getId()),
                    RuleGroup.or(leaf(b.node().getId()), leaf(c.node().getId())), leaf(d.node().getId()));
            var exam = nodeWithRule("Parcial", 5, tree);

            GraphRule root = mapper.map(snapshot(roadmap(), List.of(section("Unidad", 1, List.of(a, b, c, d, exam))),
                    List.of(), Set.of(), Set.of())).getSections().get(0).getNodes().get(4).getUnlockedBy();

            assertThat(root.getNodeOperands()).extracting(operand -> operand.getPosition()).containsExactly(0, 2);
            assertThat(root.getGroupOperands()).singleElement().satisfies(group -> {
                assertThat(group.getPosition()).isEqualTo(1);
                assertThat(group.getTarget().getNodeOperands()).extracting(operand -> operand.getPosition())
                        .containsExactly(0, 1);
            });
        }

        @Test
        void aPrunedLeafLeavesAGapInTheNumbering() {
            var a = node("A", 1);
            RuleGroup tree = RuleGroup.and(leaf(UUID.randomUUID()), leaf(a.node().getId()));
            var exam = nodeWithRule("Parcial", 2, tree);

            GraphRule root = mapper.map(snapshot(roadmap(), List.of(section("Unidad", 1, List.of(a, exam))),
                    List.of(), Set.of(), Set.of())).getSections().get(0).getNodes().get(1).getUnlockedBy();

            assertThat(root.getNodeOperands()).singleElement()
                    .satisfies(operand -> assertThat(operand.getPosition()).isEqualTo(1));
        }
    }
}
