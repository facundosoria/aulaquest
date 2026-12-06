package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItems;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-44 (T-44.5): agregar, quitar o mover a un alumno de comisión conserva sus
 * completados, sus lecturas y su XP; solo cambia qué unidades ve. El progreso
 * se guarda por cohorte y alumno-nodo, nunca por comisión. Corre contra el
 * stack HTTP real con el flag {@code roadmap-by-group} encendido; los cambios
 * de comisión los hace Courses, simulado con el doble en memoria.
 */
@SpringBootTest
class GroupMembershipChangeTest {

    private static final String API = "/api/roadmap";

    private static final long XP = 750;

    private static final String COMPLETED = "completed";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private ContentReadingRepository contentReadings;

    /** Doble de comisiones publicado por {@code StubClientsConfiguration} (mode=stub). */
    @Autowired
    private CourseGroupsClient courseGroupsClient;

    /** Doble de restricciones publicado por {@code StubClientsConfiguration} (mode=stub). */
    @Autowired
    private CourseRestrictionsClient courseRestrictionsClient;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private InventoryClient inventory;

    private MockMvc mvc;

    private InMemoryCourseGroupsClient courseGroups;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final CourseGroup group2w1 = new CourseGroup(UUID.randomUUID(), "2W1");

    private final CourseGroup group2w2 = new CourseGroup(UUID.randomUUID(), "2W2");

    private Unit unitOf2w1;

    private Unit unitOf2w2;

    private Unit commonUnit;

    /** Unidad del roadmap con una lectura y un desafío. */
    private record Unit(String sectionId, String readingId, String challengeId) {
    }

    /**
     * Cohorte con una unidad de 2W1, una de 2W2 y una común. El alumno arranca
     * en 2W1 con XP, y con la lectura y el desafío de la unidad de 2W1 y de la
     * común ya hechos.
     */
    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseGroups = (InMemoryCourseGroupsClient) courseGroupsClient;
        InMemoryCourseRestrictionsClient courseRestrictions =
                (InMemoryCourseRestrictionsClient) courseRestrictionsClient;
        courseGroups.reset();
        courseRestrictions.reset();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(invocation -> new StudentLives(invocation.getArgument(0), invocation.getArgument(1), 3, 0));
        UUID courseSectionOf2w1 = UUID.randomUUID();
        UUID courseSectionOf2w2 = UUID.randomUUID();
        courseRestrictions.restrict(courseSectionOf2w1, Operator.ANY, group2w1.id());
        courseRestrictions.restrict(courseSectionOf2w2, Operator.ANY, group2w2.id());
        unitOf2w1 = unit(1, courseSectionOf2w1);
        unitOf2w2 = unit(2, courseSectionOf2w2);
        commonUnit = unit(3, UUID.randomUUID());
        enroll();
        courseGroups.assign(course, student, group2w1);
        complete(unitOf2w1);
        complete(commonUnit);
    }

    @Test
    @DisplayName("agregar al alumno a otra comisión suma una vista y no toca su progreso")
    void addingAGroupKeepsTheProgress() throws Exception {
        courseGroups.assign(course, student, group2w1, group2w2);

        assertProgressIsIntact();
        progress(group2w1).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.xp_total").value((int) XP))
                .andExpect(jsonPath(statusOf(unitOf2w1.readingId())).value(COMPLETED))
                .andExpect(jsonPath(statusOf(unitOf2w1.challengeId())).value(COMPLETED));
        progress(group2w2).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.xp_total").value((int) XP))
                .andExpect(jsonPath(statusOf(commonUnit.challengeId())).value(COMPLETED))
                .andExpect(jsonPath("$.data.nodes[*].node_id").value(hasItems(
                        unitOf2w2.readingId(), unitOf2w2.challengeId(),
                        commonUnit.readingId(), commonUnit.challengeId())));
    }

    @Test
    @DisplayName("quitar al alumno de su comisión le oculta esa unidad, pero conserva lo que hizo en ella")
    void removingAGroupHidesTheUnitButKeepsTheProgress() throws Exception {
        courseGroups.assign(course, student);

        assertProgressIsIntact();
        roadmap(null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[*].id").value(contains(commonUnit.sectionId())));
        progress(null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.xp_total").value((int) XP))
                .andExpect(jsonPath("$.data.nodes[*].node_id").value(
                        hasItems(commonUnit.readingId(), commonUnit.challengeId())))
                .andExpect(jsonPath(statusOf(commonUnit.readingId())).value(COMPLETED));
    }

    @Test
    @DisplayName("mover al alumno de comisión cambia qué unidades ve, sin perder completados, lecturas ni XP")
    void movingToAnotherGroupChangesTheUnitsButKeepsTheProgress() throws Exception {
        courseGroups.assign(course, student, group2w2);

        assertProgressIsIntact();
        roadmap(null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[*].id")
                        .value(contains(unitOf2w2.sectionId(), commonUnit.sectionId())))
                .andExpect(jsonPath("$.data.group_selection.selected_group_id").value(group2w2.id().toString()));
        progress(null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.xp_total").value((int) XP))
                .andExpect(jsonPath("$.data.nodes[*].node_id").value(hasItems(
                        unitOf2w2.readingId(), unitOf2w2.challengeId(),
                        commonUnit.readingId(), commonUnit.challengeId())));
    }

    @Test
    @DisplayName("al volver a su comisión original, el alumno recupera a la vista lo que ya había hecho")
    void movingBackShowsThePreviousProgressAgain() throws Exception {
        courseGroups.assign(course, student, group2w2);
        progress(null).andExpect(status().isOk())
                .andExpect(jsonPath(statusOf(unitOf2w1.challengeId())).doesNotExist());

        courseGroups.assign(course, student, group2w1);

        assertProgressIsIntact();
        progress(null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.xp_total").value((int) XP))
                .andExpect(jsonPath(statusOf(unitOf2w1.readingId())).value(COMPLETED))
                .andExpect(jsonPath(statusOf(unitOf2w1.challengeId())).value(COMPLETED));
    }

    /** Completados, lecturas y XP guardados siguen exactamente como antes del cambio de comisión. */
    private void assertProgressIsIntact() {
        for (Unit done : new Unit[] {unitOf2w1, commonUnit}) {
            assertThat(completedNodes.existsByStudentIdAndNodeId(student, UUID.fromString(done.challengeId())))
                    .as("completado de %s", done.sectionId()).isTrue();
            assertThat(contentReadings.countByStudentIdAndNodeId(student, UUID.fromString(done.readingId())))
                    .as("lectura de %s", done.sectionId()).isEqualTo(1);
        }
        assertThat(completedNodes.existsByStudentIdAndNodeId(student, UUID.fromString(unitOf2w2.challengeId())))
                .isFalse();
        assertThat(studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow().getTotalXp())
                .isEqualTo(XP);
    }

    private static String statusOf(String nodeId) {
        return "$.data.nodes[?(@.node_id=='" + nodeId + "')].status";
    }

    private ResultActions roadmap(CourseGroup group) throws Exception {
        return mvc.perform(withGroup(get(API + "/courses/" + course), group).with(actingAs(Roles.STUDENT, student)));
    }

    private ResultActions progress(CourseGroup group) throws Exception {
        return mvc.perform(withGroup(get(API + "/courses/" + course + "/students/" + student + "/progress"), group)
                .with(actingAs(Roles.STUDENT, student)));
    }

    private static MockHttpServletRequestBuilder withGroup(MockHttpServletRequestBuilder request, CourseGroup group) {
        return group == null ? request : request.param("group_id", group.id().toString());
    }

    private void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        state.setLives(3);
        state.setTotalXp(XP);
        studentCourses.save(state);
    }

    /** El alumno lee el contenido por la API y supera el desafío de la unidad. */
    private void complete(Unit unit) throws Exception {
        mvc.perform(post(API + "/nodes/" + unit.readingId() + "/read").with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk());
        completedNodes.save(CompletedNodeEntity.builder()
                .studentId(student).nodeId(UUID.fromString(unit.challengeId())).build());
    }

    /** Crea una unidad anclada a una sección de Courses, con una lectura y un desafío. */
    private Unit unit(int sortOrder, UUID courseSectionId) throws Exception {
        String sectionId = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Unidad " + sortOrder + "\",\"sort_order\":" + sortOrder + "}");
        SectionEntity section = sections.findById(UUID.fromString(sectionId)).orElseThrow();
        section.setCourseSectionId(courseSectionId);
        sections.save(section);
        String readingId = create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"Lectura " + sortOrder + "\",\"sort_order\":1,\"mandatory\":false,"
                        + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}");
        String challengeId = create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Desafío " + sortOrder
                        + "\",\"sort_order\":2,\"challenge_id\":\"" + UUID.randomUUID() + "\"}");
        return new Unit(sectionId, readingId, challengeId);
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    /** Headers que inyecta el Gateway. */
    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
