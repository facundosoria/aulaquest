package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ProgressDtos.NodeProgressView;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GateService;
import com.utn.tpi.roadmap.services.MandatoryAvailabilityService;
import com.utn.tpi.roadmap.services.MandatoryAvailabilityService.AvailabilityCounts;
import com.utn.tpi.roadmap.services.NodeProgressService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-58.2 (HU-58 CA6): una zona visible de una unidad oculta no le llega al
 * alumno. El progreso, el resumen de salud, la disponibilidad de obligatorios
 * y el gate usan la misma regla que la caché de reglas: la zona y su unidad
 * tienen que estar visibles. Contra H2 con el editor y los servicios reales.
 */
@SpringBootTest
@DisplayName("Zonas de una unidad oculta")
class SubsectionVisibilityTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private NodeProgressService progress;

    @Autowired
    private MandatoryAvailabilityService availability;

    @Autowired
    private GateService gate;

    @Autowired
    private RoadmapResolver roadmaps;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private PlatformTransactionManager transactions;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private InventoryClient inventory;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private String parent;

    private String zoneNode;

    @BeforeEach
    void setUp() throws Exception {
        when(ownership.isInOrganization(any(UUID.class), eq(TestOrganization.ID))).thenReturn(true);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenAnswer(call -> Optional.of(
                new MotorChallengeDetail(call.getArgument(0), "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(call -> new StudentLives(call.getArgument(0), call.getArgument(1), 2, 0));
        enroll();
        // Una unidad visible siempre presente, y una unidad con una zona visible
        createNode(newSection("Unidad 1", 1));
        parent = newSection("Unidad 2", 2);
        zoneNode = createNode(newSubsection("Zona 2.1", 1, parent));
    }

    @Test
    void theStudentProgressLeavesOutTheZoneOfAHiddenUnit() {
        assertThat(progressNodeIds()).contains(UUID.fromString(zoneNode));

        hide(parent);

        assertThat(progressNodeIds()).doesNotContain(UUID.fromString(zoneNode));
    }

    @Test
    void theHealthSummaryDoesNotCountTheZoneOfAHiddenUnit() {
        int before = progress.healthSummary(ref(), student, null, true).totalNodes();

        hide(parent);

        assertThat(progress.healthSummary(ref(), student, null, true).totalNodes()).isEqualTo(before - 1);
    }

    @Test
    void theMandatoryAvailabilityDoesNotCountTheZoneOfAHiddenUnit() {
        int before = mandatoryTotal(availability.calculate(course, student));

        hide(parent);

        assertThat(mandatoryTotal(availability.calculate(course, student))).isEqualTo(before - 1);
    }

    @Test
    void theGateAnswersNotFoundForANodeInTheZoneOfAHiddenUnit() {
        hide(parent);

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> gate.evaluate(course, UUID.fromString(zoneNode), student))
                .satisfies(error -> assertThat(error.getStatusCode().value()).isEqualTo(404));
    }

    @Test
    void theStaffViewStillCountsTheZoneOfAHiddenUnit() {
        int before = progress.healthSummary(ref(), student, null, false).totalNodes();

        hide(parent);

        assertThat(progress.healthSummary(ref(), student, null, false).totalNodes()).isEqualTo(before);
    }

    private List<UUID> progressNodeIds() {
        return progress.progressForStudentView(ref(), student, null).nodes().stream()
                .map(NodeProgressView::nodeId)
                .toList();
    }

    private static int mandatoryTotal(AvailabilityCounts counts) {
        return counts.mandatoryAvailableCount() + counts.mandatoryCompletedCount();
    }

    private RoadmapRef ref() {
        return roadmaps.ofCourse(course);
    }

    private void hide(String sectionId) {
        new TransactionTemplate(transactions).executeWithoutResult(status ->
                sections.findById(UUID.fromString(sectionId)).ifPresent(section -> section.setVisible(false)));
    }

    private void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        studentCourses.save(state);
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
                        + "\"challenge_id\":\"" + UUID.randomUUID() + "\",\"mandatory\":true"
                        + ",\"lives_policy\":\"STANDARD\"}");
    }

    private String create(String url, String body) throws Exception {
        String response = mvc.perform(post(url).with(professor()).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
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
