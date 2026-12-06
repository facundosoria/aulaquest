package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseSection;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.BoundaryNodeDtos.BackfillReport;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodePatch;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RulesRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.dtos.StructureValidationDtos.StructureValidation;
import com.utn.tpi.roadmap.services.BoundaryNodeBackfill;
import com.utn.tpi.roadmap.services.BoundaryNodeService;
import com.utn.tpi.roadmap.services.CourseSectionsReconciliationService;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.RoadmapCloner;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapStructureValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.TypedRelationFixtures.contentNode;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * T-64.1 (HU-64): inicio y fin de cada unidad, contra H2 con las migraciones
 * reales y el editor real. Cada caso usa su propia cohorte.
 */
@SpringBootTest(properties = {
    // H2 propia para que backfill.backfill() no recorra roadmaps de otros tests.
    "spring.datasource.url=jdbc:h2:mem:roadmap-boundary-nodes;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@DisplayName("Inicio y fin de cada unidad")
class BoundaryNodesIntegrationTest {

    @Autowired
    private GraphService graph;

    @Autowired
    private CourseSectionsReconciliationService reconciliation;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private RoadmapCloner cloner;

    @Autowired
    private BoundaryNodeBackfill backfill;

    @Autowired
    private RoadmapStructureValidator structure;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private InventoryClient inventory;

    @MockitoBean
    private CourseGroupsClient groups;

    @MockitoBean
    private CourseRestrictionsClient restrictions;

    @MockitoBean
    private CourseParticipantsClient participants;

    private UUID course;

    private UUID sectionId;

    @BeforeEach
    void setUp() {
        course = UUID.randomUUID();
        sectionId = graph.createSection(course, new SectionRequest("Fundamentos", 1)).id();
    }

    @Nested
    @DisplayName("alta de la unidad")
    class Creation {

        @Test
        void aManualUnitAlreadyAnswersWithItsStartAndEnd() {
            SectionResponse created = graph.createSection(course, new SectionRequest("Estructuras", 2));

            assertThat(created.nodes()).extracting(node -> node.data().type())
                    .containsExactly(NodeType.START, NodeType.END);
            assertThat(created.nodes()).extracting(node -> node.data().name())
                    .containsExactly(BoundaryNodeService.START_NAME, BoundaryNodeService.END_NAME);
        }

        @Test
        void aUnitThatComesFromCoursesAlsoGetsThem() {
            UUID cohort = UUID.randomUUID();
            UUID courseSection = UUID.randomUUID();

            reconciliation.reconcile(cohort, List.of(new CourseSection(courseSection, "Unidad de Courses", 0)));

            List<NodeType> types = graph.getRoadmap(cohort).sections().get(0).nodes().stream()
                    .map(node -> node.data().type())
                    .toList();
            assertThat(types).containsExactly(NodeType.START, NodeType.END);
        }

        @Test
        void savesThemOptionalAndOutsideTheNumberedPositions() {
            assertThat(nodes.findBySectionOrderBySortOrderAsc(sections.findById(sectionId).orElseThrow()))
                    .allSatisfy(node -> {
                        assertThat(node.getType().isBoundary()).isTrue();
                        assertThat(node.getSortOrder()).isZero();
                        assertThat(node.isMandatory()).isFalse();
                    });
        }
    }

    @Nested
    @DisplayName("orden")
    class Order {

        @Test
        void keepsTheStartFirstAndTheEndLastWhenNodesAreInsertedAtTheTop() {
            contentNode(graph, sectionId, "Variables", 1);
            contentNode(graph, sectionId, "Bucles", 1);

            assertThat(namesOfTheUnit())
                    .containsExactly("Bienvenidos", "Bucles", "Variables", "Felicitaciones");
            assertThat(boundaryPositions()).containsOnly(0);
        }

        @Test
        void keepsThemAtTheEdgesWhenANodeMovesToTheEnd() {
            UUID variables = contentNode(graph, sectionId, "Variables", 1);
            contentNode(graph, sectionId, "Bucles", 2);

            graph.patchNode(variables, patchPosition(2));

            assertThat(namesOfTheUnit())
                    .containsExactly("Bienvenidos", "Bucles", "Variables", "Felicitaciones");
        }
    }

    @Nested
    @DisplayName("edición")
    class Editing {

        @Test
        void renamesTheStartByPatchAndKeepsItsPlace() {
            UUID start = boundaryId(NodeType.START);

            graph.patchNode(start, patchName("Arranquemos"));

            assertThat(namesOfTheUnit()).first().isEqualTo("Arranquemos");
            assertThat(nodes.findById(start).orElseThrow().getSortOrder()).isZero();
        }

        @Test
        void renamesTheEndByPutWithoutMovingItAlthoughThePutCarriesAPosition() {
            UUID end = boundaryId(NodeType.END);
            contentNode(graph, sectionId, "Variables", 1);

            graph.updateNode(end, boundaryRequest(NodeType.END, "Lo lograste", 1));

            assertThat(namesOfTheUnit()).containsExactly("Bienvenidos", "Variables", "Lo lograste");
            assertThat(nodes.findById(end).orElseThrow().getSortOrder()).isZero();
        }

        @Test
        void theTeacherCanDeleteTheStartAndRestoreIt() {
            UUID start = boundaryId(NodeType.START);
            graph.updateNode(start, boundaryRequest(NodeType.START, "Arranque", 0));

            graph.deleteNode(start);
            assertThat(nodes.findById(start)).isEmpty();

            assertThat(graph.restoreBoundaries(sectionId))
                    .singleElement()
                    .satisfies(restored -> {
                        assertThat(restored.data().type()).isEqualTo(NodeType.START);
                        assertThat(restored.data().name()).isEqualTo(BoundaryNodeService.START_NAME);
                    });
            // Lo que la unidad ya tiene no se toca: una segunda restauración no crea nada.
            assertThat(graph.restoreBoundaries(sectionId)).isEmpty();
        }

        @Test
        void rejectsCreatingAnotherEndByHand() {
            assertApiError(HttpStatus.BAD_REQUEST, "node.boundary-reserved",
                    () -> graph.createNode(sectionId, boundaryRequest(NodeType.END, "Otro fin", 1)));
        }

        @Test
        void rejectsTurningTheStartIntoContent() {
            UUID start = boundaryId(NodeType.START);

            assertApiError(HttpStatus.BAD_REQUEST, "node.boundary-reserved",
                    () -> graph.updateNode(start, boundaryRequest(NodeType.CONTENT, "Bienvenidos", 1)));
        }
    }

    @Nested
    @DisplayName("prerrequisitos")
    class Prerequisites {

        @Test
        void rejectsTheStartAsAPrerequisite() {
            UUID variables = contentNode(graph, sectionId, "Variables", 1);

            assertApiError(HttpStatus.BAD_REQUEST, "node.boundary-no-prerequisites",
                    () -> graph.addPrerequisite(variables, boundaryId(NodeType.START)));
        }

        @Test
        void rejectsARuleThatNamesTheEnd() {
            UUID variables = contentNode(graph, sectionId, "Variables", 1);
            RulesRequest rule = new RulesRequest(PrerequisiteMode.AND, List.of(boundaryId(NodeType.END)));

            assertApiError(HttpStatus.BAD_REQUEST, "node.boundary-no-prerequisites",
                    () -> graph.updateRules(variables, rule));
        }

        @Test
        void stillAcceptsPrerequisitesBetweenCommonNodes() {
            UUID variables = contentNode(graph, sectionId, "Variables", 1);
            UUID loops = contentNode(graph, sectionId, "Bucles", 2);

            assertThat(graph.addPrerequisite(loops, variables).prerequisiteNodeId()).isEqualTo(variables);
        }
    }

    @Nested
    @DisplayName("avance por comisión")
    class GroupProgress {

        // Regresión de la revisión del PR #276: GroupProgressService usa este
        // conteo como total, y el inicio y el fin nunca se completan.
        @Test
        void countsOnlyTheTopicsAndNotTheStartOrTheEnd() {
            contentNode(graph, sectionId, "Variables", 1);
            contentNode(graph, sectionId, "Bucles", 2);

            assertThat(availableNodesOf(sectionId)).isEqualTo(2L);
        }

        @Test
        void countsNothingInAUnitThatOnlyHasItsStartAndEnd() {
            assertThat(nodes.countAvailableBySection(course)).isEmpty();
        }
    }

    @Nested
    @DisplayName("clonado del roadmap")
    class Cloning {

        // RoadmapCloner copia los nodos sin pasar por GraphService: el clon
        // tiene que conservar el inicio y el fin, sin duplicarlos.
        @Test
        void theCopyKeepsTheStartAndTheEndOfEachUnitWithoutDuplicatingThem() {
            contentNode(graph, sectionId, "Variables", 1);
            UUID target = UUID.randomUUID();

            UUID copyId = cloneTo(target);

            assertThat(graph.getRoadmap(target).id()).isEqualTo(copyId);
            assertThat(namesOfTheUnitIn(target)).containsExactly("Bienvenidos", "Variables", "Felicitaciones");
        }

        @Test
        void theCopiedStartAndEndStayOptionalAndAtPositionZero() {
            UUID target = UUID.randomUUID();

            cloneTo(target);

            UUID copiedSection = graph.getRoadmap(target).sections().get(0).id();
            assertThat(nodes.findBySectionOrderBySortOrderAsc(sections.findById(copiedSection).orElseThrow()))
                    .extracting(node -> node.getType(), node -> node.getSortOrder(), node -> node.isMandatory())
                    .containsExactlyInAnyOrder(
                            tuple(NodeType.START, 0, false),
                            tuple(NodeType.END, 0, false));
        }

        @Test
        void theCopiedBoundariesAreStillGuarded() {
            UUID target = UUID.randomUUID();
            cloneTo(target);
            UUID copiedStart = graph.getRoadmap(target).sections().get(0).nodes().get(0).id();

            assertApiError(HttpStatus.BAD_REQUEST, "node.boundary-fixed",
                    () -> graph.moveNode(copiedStart, graph.getRoadmap(target).sections().get(0).id(),
                            UUID.randomUUID()));
        }

        private UUID cloneTo(UUID targetCourse) {
            RoadmapRef source = RoadmapRef.of(roadmaps.findById(graph.getRoadmap(course).id()).orElseThrow());
            return cloner.cloneRoadmap(source, targetCourse, "Copia").roadmap().roadmapId();
        }
    }

    @Nested
    @DisplayName("subsecciones (T-58.2, S2)")
    class Subsections {

        // Una subsección es una zona de su unidad: usa el inicio y el fin del
        // padre, así que ni el alta, ni el backfill ni la validación le piden propios.

        @Test
        void aSubsectionIsBornWithoutItsOwnStartAndEnd() {
            SectionResponse zone = graph.createSection(course, SectionRequest.subsection("Zona A", 1, sectionId));

            assertThat(zone.nodes()).isEmpty();
            assertThat(nodes.findBySectionOrderBySortOrderAsc(sections.findById(zone.id()).orElseThrow())).isEmpty();
        }

        @Test
        void theParentKeepsItsStartAndEndWhenItGetsASubsection() {
            graph.createSection(course, SectionRequest.subsection("Zona A", 1, sectionId));

            assertThat(namesOfTheUnit()).containsExactly(BoundaryNodeService.START_NAME,
                    BoundaryNodeService.END_NAME);
        }

        @Test
        void theBackfillLeavesTheSubsectionWithoutStartAndEnd() {
            UUID zone = graph.createSection(course, SectionRequest.subsection("Zona A", 1, sectionId)).id();

            BackfillReport report = backfill.backfill();

            assertThat(report.completedUnits()).doesNotContain(zone);
            assertThat(nodes.findBySectionOrderBySortOrderAsc(sections.findById(zone).orElseThrow())).isEmpty();
        }

        @Test
        void theStructureValidationDoesNotAskTheSubsectionForAStartOrAnEnd() {
            graph.createSection(course, SectionRequest.subsection("Zona A", 1, sectionId));
            recoveryChallenge();
            RoadmapRef ref = RoadmapRef.of(roadmaps.findById(graph.getRoadmap(course).id()).orElseThrow());

            StructureValidation validation = structure.validate(ref);

            assertThat(validation.problems()).isEmpty();
            assertThat(validation.valid()).isTrue();
        }
    }

    /**
     * Nodo de recuperación de la unidad: sin uno, la validación del roadmap
     * avisa missing_recovery (v1.13).
     */
    private void recoveryChallenge() {
        NodeRequest request = new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "Recuperación", 1,
                UUID.randomUUID(), false, LivesPolicy.RECOVERY, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null);
        graph.createNode(sectionId, request, false);
    }

    private long availableNodesOf(UUID section) {
        return nodes.countAvailableBySection(course).stream()
                .filter(row -> section.equals(row[0]))
                .map(row -> ((Number) row[1]).longValue())
                .findFirst()
                .orElse(0L);
    }

    private List<String> namesOfTheUnit() {
        return namesOfTheUnitIn(course);
    }

    private List<String> namesOfTheUnitIn(UUID cohort) {
        return graph.getRoadmap(cohort).sections().get(0).nodes().stream().map(node -> node.data().name()).toList();
    }

    private List<Integer> boundaryPositions() {
        return nodes.findBySectionOrderBySortOrderAsc(sections.findById(sectionId).orElseThrow()).stream()
                .filter(node -> node.getType().isBoundary())
                .map(node -> node.getSortOrder())
                .toList();
    }

    private UUID boundaryId(NodeType type) {
        return nodes.findBySectionOrderBySortOrderAsc(sections.findById(sectionId).orElseThrow()).stream()
                .filter(node -> node.getType() == type)
                .findFirst()
                .orElseThrow()
                .getId();
    }

    private static NodeRequest boundaryRequest(NodeType type, String name, int sortOrder) {
        return new NodeRequest(type,name,sortOrder,null,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null);
    }

    private static NodePatch patchName(String name) {
        return new NodePatch(null, name, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    private static NodePatch patchPosition(int sortOrder) {
        return new NodePatch(null, null, sortOrder, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    private static void assertApiError(HttpStatus status, String messageKey, Executable call) {
        ApiException error = assertThrows(ApiException.class, call);
        assertThat(error.getStatusCode()).isEqualTo(status);
        assertThat(error.getMessageKey()).isEqualTo(messageKey);
    }
}
