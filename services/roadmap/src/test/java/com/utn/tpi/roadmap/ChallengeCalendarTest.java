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
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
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
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET /courses/{courseId}/students/me/challenge-windows} (#447): calendario de
 * desafíos del alumno con la ventana efectiva, sobre el stack HTTP real.
 */
@SpringBootTest
class ChallengeCalendarTest {

    private static final String API = "/api/roadmap";

    private static final String NAMES = "$.data[*].name";

    private static final String STATUS_0 = "$.data[0].window_status";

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
    @DisplayName("lista los desafíos con fecha por apertura, con estado y wire snake_case")
    void listsDatedChallengesByOpening() throws Exception {
        challenge("Próximo", 1, days(3), days(6));
        challenge("Abierto sin cierre", 2, days(-2), null);
        challenge("Solo cierre", 3, null, days(4));

        calendar("").andExpect(status().isOk())
                .andExpect(jsonPath(NAMES, contains("Solo cierre", "Abierto sin cierre", "Próximo")))
                .andExpect(jsonPath("$.data[*].window_status", contains("open", "open", "upcoming")))
                .andExpect(jsonPath("$.data[2].available_from").value(days(3)))
                .andExpect(jsonPath("$.data[2].available_until").value(days(6)))
                .andExpect(jsonPath("$.data[2].course_cohort_id").value(course.toString()))
                .andExpect(jsonPath("$.data[2].section_name").value("Unidad 1"))
                .andExpect(jsonPath("$.data[2].type").value("PRACTICAL_CHALLENGE"))
                .andExpect(jsonPath("$.data[2].node_id").isNotEmpty())
                .andExpect(jsonPath("$.data[2].roadmap_id").isNotEmpty())
                .andExpect(jsonPath("$.data[2].mandatory").isBoolean());
    }

    @Test
    @DisplayName("no tiene horizonte: incluye desafíos lejanos, a diferencia de upcoming-challenges")
    void hasNoHorizon() throws Exception {
        challenge("En un año", 1, days(365), null);

        calendar("").andExpect(jsonPath(NAMES, contains("En un año")));
    }

    @Test
    @DisplayName("excluye desafíos sin fechas, ventanas vacías y contenidos")
    void excludesUndatedEmptyAndContent() throws Exception {
        updateSectionUntil(days(3));
        challenge("Imposible", 1, days(5), null);
        create(API + "/sections/" + section + "/nodes", "{\"type\":\"CONTENT\",\"name\":\"Lectura\","
                + "\"sort_order\":2,\"available_from\":\"" + days(1) + "\"}");
        challenge("Posible", 3, days(1), null);

        calendar("").andExpect(status().isOk()).andExpect(jsonPath(NAMES, contains("Posible")));
    }

    @Test
    @DisplayName("sin fecha propia ni de la unidad no sale en el calendario")
    void undatedIsNotListed() throws Exception {
        challenge("Sin fechas", 1, null, null);

        calendar("").andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("los cerrados solo salen con include_closed=true")
    void closedOnlyWhenRequested() throws Exception {
        challenge("Cerrado", 1, days(-5), days(-1));
        challenge("Abierto", 2, days(-1), days(5));

        calendar("").andExpect(jsonPath(NAMES, contains("Abierto")));
        calendar("?include_closed=true")
                .andExpect(jsonPath(NAMES, contains("Cerrado", "Abierto")))
                .andExpect(jsonPath(STATUS_0).value("closed"));
    }

    @Test
    @DisplayName("un desafío completado sale como completed aunque su ventana ya haya cerrado")
    void completedIsListed() throws Exception {
        String done = challenge("Hecho", 1, days(-5), days(-1));
        completedNodes.save(CompletedNodeEntity.builder().studentId(student).nodeId(UUID.fromString(done)).build());

        calendar("").andExpect(jsonPath(NAMES, contains("Hecho"))).andExpect(jsonPath(STATUS_0).value("completed"));
    }

    @Test
    @DisplayName("challenge_id filtra por uno o varios desafíos")
    void filtersByChallenge() throws Exception {
        UUID alfa = UUID.randomUUID();
        UUID beta = UUID.randomUUID();
        challenge("Alfa", 1, days(1), null, alfa);
        challenge("Beta", 2, days(2), null, beta);
        challenge("Gamma", 3, days(3), null);

        calendar("?challenge_id=" + alfa).andExpect(jsonPath(NAMES, contains("Alfa")));
        calendar("?challenge_id=" + alfa + "&challenge_id=" + beta)
                .andExpect(jsonPath(NAMES, contains("Alfa", "Beta")));
        calendar("?challenge_id=" + UUID.randomUUID()).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("un desafío en varios nodos sale una vez por nodo")
    void sameChallengeInTwoNodes() throws Exception {
        UUID shared = UUID.randomUUID();
        challenge("Primera vuelta", 1, days(1), days(2), shared);
        challenge("Segunda vuelta", 2, days(10), days(12), shared);

        calendar("?challenge_id=" + shared)
                .andExpect(jsonPath(NAMES, contains("Primera vuelta", "Segunda vuelta")))
                .andExpect(jsonPath("$.data[*].challenge_id", contains(shared.toString(), shared.toString())));
    }

    @Test
    @DisplayName("from/to devuelven las ventanas que se solapan con [from, to)")
    void filtersByRange() throws Exception {
        challenge("Semana 1", 1, days(1), days(7));
        challenge("Semana 3", 2, days(14), days(21));
        challenge("Desde semana 2", 3, days(8), null);

        calendar("?from=" + days(5) + "&to=" + days(10))
                .andExpect(jsonPath(NAMES, containsInAnyOrder("Semana 1", "Desde semana 2")));
        calendar("?from=" + days(7) + "&to=" + days(8)).andExpect(jsonPath("$.data.length()").value(0));
        calendar("?from=" + days(20)).andExpect(jsonPath(NAMES, contains("Desde semana 2", "Semana 3")));
    }

    @Test
    @DisplayName("from igual o posterior a to: 400 calendar.range-invalid")
    void invalidRangeIs400() throws Exception {
        calendar("?from=" + days(5) + "&to=" + days(5)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_CALENDAR_RANGE_INVALID"));
        calendar("?from=" + days(6) + "&to=" + days(5)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("una fecha que no es ISO: 400")
    void malformedDateIs400() throws Exception {
        calendar("?from=mañana").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("la condición DATE de Courses recorta la ventana, igual que en el gate")
    void coursesDateConditionAppliesToTheWindow() throws Exception {
        UUID courseSection = anchorSection();
        LocalDateTime opens = LocalDateTime.ofInstant(now.plus(Duration.ofDays(7)), restrictionProperties.zone());
        restrictions().put(courseSection, new SectionGroupRestriction(Operator.ALL, List.of(),
                List.of(new DateWindow(opens, null))));
        challenge("Desafío", 1, days(-1), days(20));

        calendar("").andExpect(jsonPath(STATUS_0).value("upcoming"))
                .andExpect(jsonPath("$.data[0].available_from").value(days(7)))
                .andExpect(jsonPath("$.data[0].available_until").value(days(20)));
    }

    @Test
    @DisplayName("con ANY y el alumno en la comisión habilitada, la fecha de Courses no aplica")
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

        calendar("").andExpect(jsonPath(STATUS_0).value("open"))
                .andExpect(jsonPath("$.data[0].available_from").value(days(-1)));
    }

    @Test
    @DisplayName("da las mismas fechas que upcoming-challenges para el mismo desafío")
    void agreesWithUpcomingChallenges() throws Exception {
        updateSectionUntil(days(4));
        challenge("Desafío", 1, days(-1), days(10));

        String calendarUntil = JsonPath.read(calendar("").andReturn().getResponse().getContentAsString(),
                "$.data[0].available_until");
        mvc.perform(get(API + "/courses/" + course + "/students/me/upcoming-challenges")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(jsonPath("$.data[0].available_until").value(calendarUntil));
    }

    @Test
    @DisplayName("Courses no responde las restricciones: 503")
    void coursesUnavailableIs503() throws Exception {
        anchorSection();
        challenge("Desafío", 1, days(1), null);
        restrictions().setUnavailable(true);

        calendar("").andExpect(status().isServiceUnavailable());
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
        return challenge(name, order, from, until, UUID.randomUUID());
    }

    private String challenge(String name, int order, String from, String until, UUID challengeId)
            throws Exception {
        StringBuilder json = new StringBuilder("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"").append(name)
                .append("\",\"sort_order\":").append(order)
                .append(",\"challenge_id\":\"").append(challengeId).append('"');
        if (from != null) {
            json.append(",\"available_from\":\"").append(from).append('"');
        }
        if (until != null) {
            json.append(",\"available_until\":\"").append(until).append('"');
        }
        return create(API + "/sections/" + section + "/nodes", json.append('}').toString());
    }

    private ResultActions calendar(String query) throws Exception {
        return mvc.perform(get(url(query)).with(actingAs(Roles.STUDENT, student)));
    }

    private String url(String query) {
        return API + "/courses/" + course + "/students/me/challenge-windows" + query;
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
