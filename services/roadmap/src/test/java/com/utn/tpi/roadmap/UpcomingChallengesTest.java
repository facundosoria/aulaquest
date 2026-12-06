package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsProperties;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.DateWindow;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET /courses/{courseId}/students/me/upcoming-challenges}: próximos desafíos
 * del alumno con la ventana efectiva de unidad y nodo, sobre el stack HTTP real.
 */
@SpringBootTest
class UpcomingChallengesTest {

    private static final String API = "/api/roadmap";

    private static final String NAMES = "$.data[*].name";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private CourseGroupsClient courseGroupsClient;

    @Autowired
    private CourseRestrictionsClient courseRestrictionsClient;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private CourseRestrictionsProperties restrictionProperties;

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

    private final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    private String section;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ((InMemoryCourseGroupsClient) courseGroupsClient).reset();
        ((InMemoryCourseRestrictionsClient) courseRestrictionsClient).reset();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor)));
        section = create(API + "/courses/" + course + "/sections", "{\"name\":\"Unidad 1\",\"sort_order\":1}");
        enroll(student);
    }

    @Test
    @DisplayName("lista abiertos por cierre y después próximos por apertura, con la ventana y snake_case")
    void listsOpenThenUpcoming() throws Exception {
        challenge("Lejano", 1, days(10), null);
        challenge("Cierra pronto", 2, days(-1), days(2));
        challenge("Abre mañana", 3, days(1), days(5));
        challenge("Cierra después", 4, null, days(4));

        upcoming("").andExpect(status().isOk())
                .andExpect(jsonPath(NAMES, contains("Cierra pronto", "Cierra después", "Abre mañana", "Lejano")))
                .andExpect(jsonPath("$.data[0].window_status").value("open"))
                .andExpect(jsonPath("$.data[0].section_name").value("Unidad 1"))
                .andExpect(jsonPath("$.data[0].type").value("PRACTICAL_CHALLENGE"))
                .andExpect(jsonPath("$.data[0].challenge_id").isNotEmpty())
                .andExpect(jsonPath("$.data[2].window_status").value("upcoming"))
                .andExpect(jsonPath("$.data[2].available_from").value(days(1)));
    }

    @Test
    @DisplayName("excluye cerrados, sin fechas, más allá del horizonte, contenidos y completados")
    void excludesWhatIsNotUpcoming() throws Exception {
        challenge("Cerrado", 1, days(-5), days(-1));
        challenge("Sin fechas", 2, null, null);
        challenge("Muy lejos", 3, days(60), null);
        create(API + "/sections/" + section + "/nodes", "{\"type\":\"CONTENT\",\"name\":\"Lectura\","
                + "\"sort_order\":4,\"available_from\":\"" + days(1) + "\"}");
        String done = challenge("Completado", 5, days(-1), days(3));
        completedNodes.save(CompletedNodeEntity.builder().studentId(student).nodeId(UUID.fromString(done)).build());
        challenge("Visible", 6, days(2), null);

        upcoming("").andExpect(status().isOk()).andExpect(jsonPath(NAMES, contains("Visible")));
        upcoming("?within_days=90").andExpect(jsonPath(NAMES, contains("Visible", "Muy lejos")));
    }

    @Test
    @DisplayName("la fecha de la unidad recorta la del nodo")
    void sectionWindowLimitsTheNode() throws Exception {
        updateSectionUntil(days(3));
        challenge("Desafío", 1, days(-1), days(10));

        upcoming("").andExpect(jsonPath("$.data[0].available_until").value(days(3)));
    }

    @Test
    @DisplayName("si la unidad cierra antes de que abra el nodo, la ventana queda vacía y no se lista")
    void emptyIntersectionIsNotListed() throws Exception {
        updateSectionUntil(days(3));
        challenge("Imposible", 1, days(5), null);
        challenge("Posible", 2, days(1), null);

        upcoming("").andExpect(status().isOk()).andExpect(jsonPath(NAMES, contains("Posible")));
    }

    @Test
    @DisplayName("una condición DATE de Courses que abre después recorta la ventana, como en el gate")
    void coursesDateConditionDelaysTheWindow() throws Exception {
        UUID courseSection = anchorSection();
        LocalDateTime opens = LocalDateTime.ofInstant(now.plus(Duration.ofDays(7)), restrictionProperties.zone());
        restrictions().put(courseSection, new SectionGroupRestriction(Operator.ALL, List.of(),
                List.of(new DateWindow(opens, null))));
        challenge("Desafío", 1, days(-1), days(20));

        upcoming("").andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].window_status").value("upcoming"))
                .andExpect(jsonPath("$.data[0].available_from").value(days(7)))
                .andExpect(jsonPath("$.data[0].available_until").value(days(20)));
    }

    @Test
    @DisplayName("con ANY, estar en la comisión habilitada deja sin efecto la fecha de Courses")
    void anyWithStudentGroupIgnoresTheDate() throws Exception {
        UUID courseSection = anchorSection();
        CourseGroup group = new CourseGroup(UUID.randomUUID(), "2W1");
        InMemoryCourseGroupsClient groups = (InMemoryCourseGroupsClient) courseGroupsClient;
        groups.addGroup(course, group);
        groups.assign(course, student, group);
        LocalDateTime opens = LocalDateTime.ofInstant(now.plus(Duration.ofDays(7)), restrictionProperties.zone());
        restrictions().put(courseSection, new SectionGroupRestriction(Operator.ANY, List.of(group.id()),
                List.of(new DateWindow(opens, null))));
        challenge("Desafío", 1, days(-1), days(20));

        upcoming("").andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].window_status").value("open"))
                .andExpect(jsonPath("$.data[0].available_from").value(days(-1)));
    }

    @Test
    @DisplayName("una unidad anclada que Courses no reconoce no se lista: el gate la rechaza")
    void unresolvedUnitIsNotListed() throws Exception {
        challenge("Desafío", 1, days(1), null);
        restrictions().markMissing(anchorSection());

        upcoming("").andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("Courses no responde las restricciones: 503, nunca se asume la ventana")
    void coursesUnavailableIs503() throws Exception {
        anchorSection();
        challenge("Desafío", 1, days(1), null);
        restrictions().setUnavailable(true);

        upcoming("").andExpect(status().isServiceUnavailable());
    }

    @Test
    @DisplayName("respeta limit")
    void respectsLimit() throws Exception {
        challenge("Alfa", 1, days(1), null);
        challenge("Beta", 2, days(2), null);

        upcoming("?limit=1").andExpect(jsonPath(NAMES, contains("Alfa")));
    }

    @Test
    @DisplayName("limit o within_days fuera de rango: 400")
    void rejectsOutOfRange() throws Exception {
        upcoming("?limit=0").andExpect(status().isBadRequest());
        upcoming("?limit=51").andExpect(status().isBadRequest());
        upcoming("?within_days=181").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("alumno no matriculado: 403")
    void notEnrolledIsForbidden() throws Exception {
        mvc.perform(get(url("")).with(actingAs(Roles.STUDENT, UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("sin identidad: 401")
    void anonymousIsUnauthorized() throws Exception {
        mvc.perform(get(url(""))).andExpect(status().isUnauthorized());
    }

    @Test
    void individualExtensionIsSharedByGateProgressUpcomingAndCalendarUntilRevoked() throws Exception {
        org.mockito.Mockito.when(inventory.fetchLives(course, student))
                .thenReturn(new StudentLives(course, student, 3, 0));
        String node = challenge("Reopened", 1, days(-5), days(-1));
        String exceptionUrl = API + "/nodes/" + node + "/student-exceptions/" + student;
        String progressNode = "$.data.nodes[?(@.node_id == '" + node + "')]";
        upcoming("").andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(put(exceptionUrl).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"available_until\":\"" + days(5) + "\",\"allowed_retries\":4}"))
                .andExpect(status().isOk());

        upcoming("").andExpect(status().isOk()).andExpect(jsonPath(NAMES, contains("Reopened")))
                .andExpect(jsonPath("$.data[0].available_until").value(days(5)));
        mvc.perform(get(API + "/courses/" + course + "/students/me/challenge-windows")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].window_status").value("open"))
                .andExpect(jsonPath("$.data[0].available_until").value(days(5)));
        mvc.perform(get(API + "/courses/" + course + "/nodes/" + node + "/eligibility")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.effective_until").value(days(5)));
        mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/progress")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk()).andExpect(jsonPath(progressNode + ".status", contains("enabled")));

        UUID otherStudent = UUID.randomUUID();
        enroll(otherStudent);
        mvc.perform(get(url("")).with(actingAs(Roles.STUDENT, otherStudent)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(delete(exceptionUrl).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isNoContent());
        upcoming("").andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/progress")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath(progressNode + ".block_reason", contains("date_restricted")));
    }

    private InMemoryCourseRestrictionsClient restrictions() {
        return (InMemoryCourseRestrictionsClient) courseRestrictionsClient;
    }

    private UUID anchorSection() {
        UUID courseSection = UUID.randomUUID();
        SectionEntity entity = sections.findById(UUID.fromString(section)).orElseThrow();
        entity.setCourseSectionId(courseSection);
        sections.save(entity);
        return courseSection;
    }

    private void updateSectionUntil(String until) throws Exception {
        mvc.perform(put(API + "/sections/" + section)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unidad 1\",\"sort_order\":1,\"available_until\":\"" + until + "\"}"))
                .andExpect(status().isOk());
    }

    private String days(int amount) {
        return now.plus(Duration.ofDays(amount)).toString();
    }

    private String challenge(String name, int order, String from, String until) throws Exception {
        StringBuilder json = new StringBuilder("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"").append(name)
                .append("\",\"sort_order\":").append(order)
                .append(",\"challenge_id\":\"").append(UUID.randomUUID()).append('"');
        if (from != null) {
            json.append(",\"available_from\":\"").append(from).append('"');
        }
        if (until != null) {
            json.append(",\"available_until\":\"").append(until).append('"');
        }
        return create(API + "/sections/" + section + "/nodes", json.append('}').toString());
    }

    private ResultActions upcoming(String query) throws Exception {
        return mvc.perform(get(url(query)).with(actingAs(Roles.STUDENT, student)));
    }

    private String url(String query) {
        return API + "/courses/" + course + "/students/me/upcoming-challenges" + query;
    }

    private void enroll(UUID studentId) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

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
