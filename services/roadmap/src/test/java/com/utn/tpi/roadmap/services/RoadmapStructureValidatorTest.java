package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.StructureValidationDtos.ProblemCode;
import com.utn.tpi.roadmap.dtos.StructureValidationDtos.StructureProblem;
import com.utn.tpi.roadmap.dtos.StructureValidationDtos.StructureValidation;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.services.rulecache.RuleReads;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.utn.tpi.roadmap.rules.RuleGroup.leaf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * T-64.2: inicio y fin en cada unidad, y camino desde el inicio con la misma
 * regla que el gate (árbol podado, lista plana sin podar). Sin base de datos.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("RoadmapStructureValidator")
class RoadmapStructureValidatorTest {

    @Mock
    private RoadmapRepository roadmaps;

    @Mock
    private RuleReads ruleReads;

    private final RoadmapEntity roadmap = withId(new RoadmapEntity());

    private final SectionEntity basics = section("Fundamentos");

    private final RoadmapRef ref = RoadmapRef.primaryOf(UUID.randomUUID(), roadmap.getId());

    /** Nodo de recuperación del roadmap, para lo que tiene que quedar válido (v1.13). */
    private NodeEntity recovery;

    private static <T> T withId(T entity) {
        ReflectionTestUtils.setField(entity, "id", UUID.randomUUID());
        return entity;
    }

    private SectionEntity section(String name) {
        SectionEntity section = withId(new SectionEntity());
        section.setName(name);
        section.setRoadmap(roadmap);
        roadmap.getSections().add(section);
        return section;
    }

    private static NodeEntity node(SectionEntity section, NodeType type, String name) {
        NodeEntity node = withId(new NodeEntity());
        node.setType(type);
        node.setName(name);
        node.setSection(section);
        section.getNodes().add(node);
        return node;
    }

    private static NodeEntity topic(SectionEntity section, String name) {
        return node(section, NodeType.CONTENT, name);
    }

    private void withBoundaries(SectionEntity section) {
        boolean hasStart = section.getNodes().stream().anyMatch(node -> node.getType() == NodeType.START);
        boolean hasEnd = section.getNodes().stream().anyMatch(node -> node.getType() == NodeType.END);
        if (!hasStart) {
            node(section, NodeType.START, "Bienvenidos");
        }
        if (!hasEnd) {
            node(section, NodeType.END, "Felicitaciones");
        }
    }

    private void requires(NodeEntity node, PrerequisiteMode mode, UUID... required) {
        when(ruleReads.nodeMode(node.getId())).thenReturn(mode);
        when(ruleReads.nodeRequirements(node.getId())).thenReturn(List.of(required));
    }

    private void storedTree(NodeEntity node, RuleGroup tree) {
        when(ruleReads.tree(node.getId(), RuleOwnerType.NODE)).thenReturn(Optional.of(tree));
    }

    private RoadmapStructureValidator validator() {
        return new RoadmapStructureValidator(roadmaps, ruleReads);
    }

    private StructureValidation validate(boolean boundaryValidation) {
        if (!boundaryValidation) {
            roadmap.getSections().forEach(this::withBoundaries);
        }
        return validator().validate(ref);
    }

    @BeforeEach
    void setUp() {
        when(roadmaps.findById(roadmap.getId())).thenReturn(Optional.of(roadmap));
        when(ruleReads.tree(any(), eq(RuleOwnerType.NODE))).thenReturn(Optional.empty());
        when(ruleReads.nodeRequirements(any())).thenReturn(List.of());
        when(ruleReads.nodeMode(any())).thenReturn(PrerequisiteMode.AND);
        recovery = node(basics, NodeType.PRACTICAL_CHALLENGE, "Recuperación");
        recovery.setLivesPolicy(LivesPolicy.RECOVERY);
    }

    @Nested
    @DisplayName("nodo de recuperación")
    class Recovery {

        @Test
        void aRoadmapWithARecoveryNodeHasNoProblem() {
            assertThat(validate(false).valid()).isTrue();
        }

        @Test
        void aRoadmapWithoutAnyRecoveryNodeSaysSoForTheWholeRoadmap() {
            withoutRecoveryNode();

            assertThat(validate(false).problems()).containsExactly(
                    new StructureProblem(ProblemCode.MISSING_RECOVERY, null, null, roadmap.getName()));
            assertThat(validate(false).valid()).isFalse();
        }

        @Test
        void theRecoveryProblemComesAfterTheProblemsOfEachUnit() {
            withoutRecoveryNode();
            NodeEntity loops = topic(basics, "Bucles");
            requires(loops, PrerequisiteMode.AND, UUID.randomUUID());

            assertThat(validate(true).problems()).extracting(StructureProblem::code)
                    .containsExactly(ProblemCode.NODE_WITHOUT_PATH, ProblemCode.MISSING_RECOVERY);
        }

        @Test
        void aRecoveryNodeOfAnotherUnitIsEnough() {
            withoutRecoveryNode();
            SectionEntity structures = section("Estructuras");
            node(structures, NodeType.PRACTICAL_CHALLENGE, "Recuperación").setLivesPolicy(LivesPolicy.RECOVERY);

            assertThat(validate(false).valid()).isTrue();
        }

        @Test
        void aRecoveryNodeInAHiddenUnitDoesNotCount() {
            // El alumno no llega a la unidad oculta: el gate le responde 404 y el nodo
            // no es iniciable, así que el aviso tiene que quedar visible.
            basics.setVisible(false);

            assertThat(validate(false).problems()).containsExactly(
                    new StructureProblem(ProblemCode.MISSING_RECOVERY, null, null, roadmap.getName()));
            assertThat(validate(false).valid()).isFalse();
        }

        @Test
        void aRecoveryNodeInAVisibleZoneOfAHiddenUnitDoesNotCount() {
            // isVisibleToStudent es transitivo: una zona visible dentro de una oculta no llega.
            SectionEntity zone = section("Zona");
            zone.setParentSection(basics);
            basics.setVisible(false);
            basics.getNodes().remove(recovery);
            node(zone, NodeType.PRACTICAL_CHALLENGE, "Recuperación").setLivesPolicy(LivesPolicy.RECOVERY);

            assertThat(validate(false).problems()).containsExactly(
                    new StructureProblem(ProblemCode.MISSING_RECOVERY, null, null, roadmap.getName()));
        }

        @Test
        void anEmptyRoadmapIsNotValidEither() {
            // El invariante es bloqueante: un roadmap recién creado y vacío tampoco está listo.
            roadmap.getSections().clear();

            assertThat(validate(false).problems()).containsExactly(
                    new StructureProblem(ProblemCode.MISSING_RECOVERY, null, null, roadmap.getName()));
            assertThat(validate(false).valid()).isFalse();
        }

        private void withoutRecoveryNode() {
            basics.getNodes().remove(recovery);
        }
    }

    @Nested
    @DisplayName("inicio y fin")
    class Boundaries {

        @Test
        void aUnitWithBothAndFreeTopicsIsValid() {
            withBoundaries(basics);
            topic(basics, "Variables");

            StructureValidation validation = validate(true);

            assertThat(validation.valid()).isTrue();
            assertThat(validation.problems()).isEmpty();
            assertThat(validation.roadmapId()).isEqualTo(roadmap.getId());
        }

        @Test
        void aUnitWithoutStartOrEndIsStillValid() {
            // El profesor puede borrar el inicio y el fin (HU-64): no son un problema.
            topic(basics, "Variables");
            SectionEntity structures = section("Estructuras");
            node(structures, NodeType.END, "Felicitaciones");

            assertThat(validate(true).valid()).isTrue();
            assertThat(validate(true).problems()).isEmpty();
        }

        @Test
        void aMissingRoadmapIs404() {
            RoadmapRef missing = RoadmapRef.primaryOf(UUID.randomUUID(), UUID.randomUUID());

            assertThatThrownBy(() -> validator().validate(missing)).isInstanceOf(ApiException.class);
        }
    }

    @Nested
    @DisplayName("camino desde el inicio")
    class Path {

        @Test
        void aFlatAndOnARemovedTopicLeavesTheNodeWithoutPath() {
            NodeEntity loops = topic(basics, "Bucles");
            requires(loops, PrerequisiteMode.AND, UUID.randomUUID());

            assertThat(validate(false).problems()).containsExactly(
                    new StructureProblem(ProblemCode.NODE_WITHOUT_PATH, basics.getId(), loops.getId(), "Bucles"));
        }

        @Test
        void theNodesThatRequireAStrandedNodeAreStrandedToo() {
            NodeEntity loops = topic(basics, "Bucles");
            NodeEntity exam = topic(basics, "Parcial");
            requires(loops, PrerequisiteMode.AND, UUID.randomUUID());
            requires(exam, PrerequisiteMode.AND, loops.getId());

            assertThat(validate(false).problems()).extracting(StructureProblem::nodeId)
                    .containsExactly(loops.getId(), exam.getId());
        }

        @Test
        void aChainOfActiveRequirementsHasAPath() {
            NodeEntity variables = topic(basics, "Variables");
            NodeEntity loops = topic(basics, "Bucles");
            NodeEntity exam = topic(basics, "Parcial");
            requires(exam, PrerequisiteMode.AND, loops.getId());
            requires(loops, PrerequisiteMode.AND, variables.getId());

            assertThat(validate(false).valid()).isTrue();
        }

        @Test
        void aFlatOrWithOneActiveAlternativeHasAPath() {
            NodeEntity variables = topic(basics, "Variables");
            NodeEntity loops = topic(basics, "Bucles");
            requires(loops, PrerequisiteMode.OR, UUID.randomUUID(), variables.getId());

            assertThat(validate(false).valid()).isTrue();
        }

        @Test
        void aStoredTreeDropsItsRemovedLeavesLikeTheGate() {
            NodeEntity variables = topic(basics, "Variables");
            NodeEntity exam = topic(basics, "Parcial");
            storedTree(exam, RuleGroup.and(leaf(variables.getId()), leaf(UUID.randomUUID())));

            assertThat(validate(false).valid()).isTrue();
        }

        @Test
        void aStoredTreeOnAStrandedNodeIsStranded() {
            NodeEntity loops = topic(basics, "Bucles");
            NodeEntity exam = topic(basics, "Parcial");
            requires(loops, PrerequisiteMode.AND, UUID.randomUUID());
            storedTree(exam, RuleGroup.and(leaf(loops.getId())));

            assertThat(validate(false).problems()).extracting(StructureProblem::nodeId).contains(exam.getId());
        }

        @Test
        void aNestedOrInAStoredTreeNeedsOnlyOneBranch() {
            NodeEntity variables = topic(basics, "Variables");
            NodeEntity loops = topic(basics, "Bucles");
            NodeEntity exam = topic(basics, "Parcial");
            requires(loops, PrerequisiteMode.AND, UUID.randomUUID());
            storedTree(exam, RuleGroup.and(leaf(variables.getId()),
                    RuleGroup.or(leaf(loops.getId()), leaf(variables.getId()))));

            assertThat(validate(false).problems()).extracting(StructureProblem::nodeId)
                    .containsExactly(loops.getId());
        }

        @Test
        void aMinimumXpDoesNotBlockThePath() {
            NodeEntity exam = topic(basics, "Parcial");
            storedTree(exam, RuleGroup.and().withMinXp(500L));

            assertThat(validate(false).valid()).isTrue();
        }

        @Test
        void startAndEndAreNeverReported() {
            withBoundaries(basics);

            assertThat(validate(true).valid()).isTrue();
        }
    }

    @Nested
    @DisplayName("al dar de baja")
    class Removal {

        @Test
        void removingTheOnlyRequirementOfAnAndIs409WithTheNodeName() {
            NodeEntity variables = topic(basics, "Variables");
            NodeEntity loops = topic(basics, "Bucles");
            requires(loops, PrerequisiteMode.AND, variables.getId());

            assertThatThrownBy(() -> validator().requireNoNodeLosesItsPath(roadmap, List.of(variables.getId())))
                    .isInstanceOfSatisfying(ApiException.class, error -> {
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(error.getMessageKey()).isEqualTo("node.leaves-without-path");
                        assertThat(error.getArgs()).containsExactly("Bucles");
                    });
        }

        @Test
        void listsEveryNodeThatWouldBeStranded() {
            NodeEntity variables = topic(basics, "Variables");
            NodeEntity loops = topic(basics, "Bucles");
            NodeEntity exam = topic(basics, "Parcial");
            requires(loops, PrerequisiteMode.AND, variables.getId());
            requires(exam, PrerequisiteMode.AND, loops.getId());

            assertThatThrownBy(() -> validator().requireNoNodeLosesItsPath(roadmap, List.of(variables.getId())))
                    .isInstanceOfSatisfying(ApiException.class,
                            error -> assertThat(error.getArgs()).containsExactly("Bucles, Parcial"));
        }

        @Test
        void removingOneAlternativeOfAnOrIsAllowed() {
            NodeEntity variables = topic(basics, "Variables");
            NodeEntity types = topic(basics, "Tipos");
            NodeEntity loops = topic(basics, "Bucles");
            requires(loops, PrerequisiteMode.OR, variables.getId(), types.getId());

            assertThatCode(() -> validator().requireNoNodeLosesItsPath(roadmap, List.of(variables.getId())))
                    .doesNotThrowAnyException();
        }

        @Test
        void removingANodeNobodyRequiresIsAllowed() {
            NodeEntity variables = topic(basics, "Variables");
            topic(basics, "Bucles");

            assertThatCode(() -> validator().requireNoNodeLosesItsPath(roadmap, List.of(variables.getId())))
                    .doesNotThrowAnyException();
        }

        @Test
        void aNodeThatAlreadyHadNoPathDoesNotBlockAnotherRemoval() {
            NodeEntity stranded = topic(basics, "Viejo");
            NodeEntity variables = topic(basics, "Variables");
            requires(stranded, PrerequisiteMode.AND, UUID.randomUUID());

            assertThatCode(() -> validator().requireNoNodeLosesItsPath(roadmap, List.of(variables.getId())))
                    .doesNotThrowAnyException();
        }

        @Test
        void aNodeOfAnotherUnitThatRequiresItBlocksTheRemoval() {
            NodeEntity variables = topic(basics, "Variables");
            SectionEntity structures = section("Estructuras");
            NodeEntity arrays = topic(structures, "Arreglos");
            requires(arrays, PrerequisiteMode.AND, variables.getId());

            assertThatThrownBy(() -> validator().requireNoNodeLosesItsPath(roadmap, List.of(variables.getId())))
                    .isInstanceOfSatisfying(ApiException.class,
                            error -> assertThat(error.getArgs()).containsExactly("Arreglos"));
        }
    }
}
