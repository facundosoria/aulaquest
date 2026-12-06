package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.BoundaryNodeDtos.BackfillReport;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.services.BoundaryNodeBackfill;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.RoadmapStructureValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.TypedRelationFixtures.contentNode;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-64.3 (HU-64): una unidad de antes de T-64.1 queda con su inicio y su fin
 * y el roadmap pasa la validación de T-64.2. Contra H2 con el editor real.
 */
@SpringBootTest(properties = {
    // H2 propia para que el backfill solo recorra los roadmaps de este test (roadmaps.findAll).
    "spring.datasource.url=jdbc:h2:mem:roadmap-backfill;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@DisplayName("Completar inicio y fin de las unidades existentes")
class BoundaryNodeBackfillIntegrationTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private BoundaryNodeBackfill backfill;

    @Autowired
    private RoadmapStructureValidator validator;

    @Autowired
    private RoadmapResolver resolver;

    @Autowired
    private GraphService graph;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private UUID course;

    private UUID oldUnit;

    @BeforeEach
    void setUp() {
        course = UUID.randomUUID();
        graph.createSection(course, new SectionRequest("Fundamentos", 1));
        oldUnit = unitFromBeforeTheBoundaries("Estructuras", 2);
        contentNode(graph, oldUnit, "Arreglos", 1);
        UUID recoveryUnit = graph.createSection(course, new SectionRequest("Recuperación", 3)).id();
        recoveryNode(recoveryUnit);
    }

    // El invariante del roadmap exige un nodo de recuperación iniciable: sin él la validación
    // reporta missing_recovery y el escenario no podría esperar problems() vacío.
    private void recoveryNode(UUID sectionId) {
        NodeRequest request = new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "Recuperación", 1,
                UUID.randomUUID(), false, LivesPolicy.RECOVERY, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null);
        graph.createNode(sectionId, request, false);
    }

    // Una unidad de antes de T-64.1: se guarda directo, sin pasar por el
    // editor, que ya le crearía el inicio y el fin.
    private UUID unitFromBeforeTheBoundaries(String name, int sortOrder) {
        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow();
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setName(name);
        section.setSortOrder(sortOrder);
        return sections.save(section).getId();
    }

    private List<NodeType> typesOf(UUID sectionId) {
        return graph.getRoadmap(course).sections().stream()
                .filter(section -> section.id().equals(sectionId))
                .flatMap(section -> section.nodes().stream())
                .map(node -> node.data().type())
                .toList();
    }

    private static RequestPostProcessor as(String role) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", UUID.randomUUID().toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }

    @Test
    void anOldUnitGetsItsStartAndEndAroundItsTopics() {
        assertThat(typesOf(oldUnit)).containsExactly(NodeType.CONTENT);

        BackfillReport report = backfill.backfill();

        assertThat(report.completedUnits()).contains(oldUnit);
        assertThat(typesOf(oldUnit)).containsExactly(NodeType.START, NodeType.CONTENT, NodeType.END);
    }

    @Test
    void afterwardsTheRoadmapPassesTheValidation() {
        // Sin inicio ni fin la unidad ya era válida: el profesor puede borrarlos (HU-64).
        backfill.backfill();

        assertThat(validator.validate(resolver.ofCourse(course)).problems()).isEmpty();
    }

    @Test
    void runningItAgainCreatesNothing() {
        backfill.backfill();

        BackfillReport again = backfill.backfill();

        assertThat(again.completedUnits()).doesNotContain(oldUnit);
        assertThat(typesOf(oldUnit)).containsExactly(NodeType.START, NodeType.CONTENT, NodeType.END);
    }

    @Test
    void aUnitBuiltWithTheEditorIsLeftAsItWas() {
        UUID current = graph.getRoadmap(course).sections().get(0).id();

        BackfillReport report = backfill.backfill();

        assertThat(report.completedUnits()).doesNotContain(current);
        assertThat(typesOf(current)).containsExactly(NodeType.START, NodeType.END);
    }

    // Una unidad vigente de un roadmap dado de baja no se puede cargar con su
    // roadmap: la pasada la saltea en lugar de fallar.
    @Test
    void skipsTheUnitsOfARemovedRoadmap() {
        UUID otherCourse = UUID.randomUUID();
        UUID orphan = graph.createSection(otherCourse, new SectionRequest("Huérfana", 1)).id();
        RoadmapEntity removed = roadmaps.findByCourseCohortIdAndPrimaryTrue(otherCourse).orElseThrow();
        removed.softDelete();
        roadmaps.save(removed);

        BackfillReport report = backfill.backfill();

        assertThat(report.completedUnits()).contains(oldUnit).doesNotContain(orphan);
    }

    @Test
    void theAdminRunsItAndGetsTheReport() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

        mvc.perform(post(API + "/admin/boundary-nodes/backfill").with(as(Roles.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.checked_units").isNumber())
                .andExpect(jsonPath("$.data.created_nodes").isNumber())
                .andExpect(jsonPath("$.data.completed_units[?(@ == '" + oldUnit + "')]").isNotEmpty());
    }

    @Test
    void aProfessorCannotRunIt() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

        mvc.perform(post(API + "/admin/boundary-nodes/backfill").with(as(Roles.COURSE_PROFESSOR)))
                .andExpect(status().isForbidden());
        assertThat(typesOf(oldUnit)).containsExactly(NodeType.CONTENT);
    }
}
