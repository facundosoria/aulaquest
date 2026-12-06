package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.MandatoryAvailabilityService;
import com.utn.tpi.roadmap.services.MandatoryAvailabilityService.AvailabilityCounts;
import com.utn.tpi.roadmap.services.NodeProgressService;
import com.utn.tpi.roadmap.services.NodeProgressService.HealthSummary;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-58.2 (revisión de la PR 316): lo que {@code SubsectionVisibilityTest} no
 * cubre del alumno y las zonas ocultas: el endpoint del avance, una zona oculta
 * de una unidad visible, la vista docente del avance y los nodos ya superados
 * en el resumen de salud y en la disponibilidad. Contra H2.
 */
@SpringBootTest
@DisplayName("Zonas ocultas en el avance del alumno")
class SubsectionStudentVisibilityTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private NodeProgressService progress;

    @Autowired
    private MandatoryAvailabilityService availability;

    @Autowired
    private RoadmapResolver resolver;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private PlatformTransactionManager transactions;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private InventoryClient inventory;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private String unit;

    private String zone;

    private String zoneNode;

    private String shownUnit;

    private String shownNode;

    @BeforeEach
    void setUp() throws Exception {
        when(ownership.isInOrganization(any(UUID.class), eq(TestOrganization.ID))).thenReturn(true);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenAnswer(call -> Optional.of(
                new MotorChallengeDetail(call.getArgument(0), "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(call -> new StudentLives(call.getArgument(0), call.getArgument(1), 3, 0));
        enroll();
        shownUnit = newSection("Unidad visible", 1);
        shownNode = createNode(shownUnit);
        unit = newSection("Unidad 1", 2);
        zone = newSubsection("1.1", 1, unit);
        zoneNode = createNode(zone);
    }

    @Nested
    @DisplayName("avance del alumno")
    class StudentProgress {

        @Test
        void theProgressEndpointLeavesOutAVisibleZoneOfAHiddenUnit() throws Exception {
            hide(unit);

            List<String> nodes = progressNodes();

            assertThat(nodes).contains(shownNode).doesNotContain(zoneNode);
        }

        @Test
        void aHiddenZoneOfAVisibleUnitIsLeftOut() throws Exception {
            hide(zone);

            assertThat(progressNodes()).contains(shownNode).doesNotContain(zoneNode);
        }

        @Test
        void theTeacherViewOfTheProgressStillCountsTheZone() throws Exception {
            hide(unit);

            List<String> nodes = readOnly(() -> progress.progressFor(resolver.ofCourse(course), student, null)
                    .nodes().stream().map(view -> view.nodeId().toString()).toList());

            assertThat(nodes).contains(shownNode, zoneNode);
        }
    }

    @Nested
    @DisplayName("resumen de salud")
    class Health {

        @Test
        void theStudentSummaryDoesNotCountACompletedNodeOfThatZone() {
            pass(zoneNode);
            HealthSummary before = summary(true);

            hide(unit);
            HealthSummary after = summary(true);

            assertThat(before.completedNodes()).isEqualTo(1);
            assertThat(after.completedNodes()).isZero();
        }

        private HealthSummary summary(boolean studentView) {
            return progress.healthSummary(resolver.ofCourse(course), student, null, studentView);
        }
    }

    @Nested
    @DisplayName("disponibilidad de obligatorios")
    class Availability {

        @Test
        void aCompletedNodeOfThatZoneDoesNotCountEither() {
            pass(zoneNode);
            AvailabilityCounts before = availability.calculate(course, student);

            hide(unit);
            AvailabilityCounts after = availability.calculate(course, student);

            assertThat(before.mandatoryCompletedCount()).isEqualTo(1);
            assertThat(after.mandatoryCompletedCount()).isZero();
        }
    }

    private List<String> progressNodes() throws Exception {
        String body = mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/progress")
                        .with(request -> {
                            request.addHeader("X-Principal-Type", "user");
                            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
                            request.addHeader("X-User-Id", student.toString());
                            request.addHeader("X-User-Roles", Roles.STUDENT);
                            return request;
                        }))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.nodes[*].node_id");
    }

    private void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        studentCourses.save(state);
    }

    private void pass(String nodeId) {
        completedNodes.save(CompletedNodeEntity.builder().studentId(student).nodeId(UUID.fromString(nodeId)).build());
    }

    private void hide(String sectionId) {
        new TransactionTemplate(transactions).executeWithoutResult(status ->
                sections.findById(UUID.fromString(sectionId)).ifPresent(section -> section.setVisible(false)));
    }

    private <T> T readOnly(java.util.function.Supplier<T> read) {
        TransactionTemplate template = new TransactionTemplate(transactions);
        template.setReadOnly(true);
        return template.execute(status -> read.get());
    }

    private String newSection(String name, int order) throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"" + name + "\",\"sort_order\":" + order + "}");
    }

    private String newSubsection(String name, int order, String parentId) throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"" + name + "\",\"sort_order\":" + order + ",\"parent_section_id\":\"" + parentId + "\"}");
    }

    private String createNode(String sectionId) throws Exception {
        return create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":1,"
                        + "\"challenge_id\":\"" + UUID.randomUUID() + "\",\"mandatory\":true,"
                        + "\"lives_policy\":\"STANDARD\"}");
    }

    private String create(String url, String body) throws Exception {
        String response = mvc.perform(json(post(url), body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.with(professor()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private RequestPostProcessor professor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
