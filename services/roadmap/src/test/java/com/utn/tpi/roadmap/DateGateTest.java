package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.DateWindow;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-44 / T-10.1 §3.6: el gate evalúa las condiciones {@code DATE} de Courses
 * (opción R) con ventana inclusiva-exclusiva, combinadas con el operador
 * {@code ALL}/{@code ANY} y con las condiciones {@code GROUP} (T-44.3). Stack
 * HTTP real con el flag {@code roadmap-by-group} encendido.
 */
@SpringBootTest
class DateGateTest {

    private static final String API = "/api/roadmap";

    private static final String REASON = "$.data.reason";

    private static final String ELIGIBLE = "$.data.eligible";

    private static final LocalDateTime WINDOW_PAST = LocalDateTime.of(2000, 1, 1, 0, 0);

    private static final LocalDateTime WINDOW_FUTURE = LocalDateTime.of(2999, 1, 1, 0, 0);

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private CourseGroupsClient courseGroupsClient;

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

    private InMemoryCourseRestrictionsClient courseRestrictions;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final CourseGroup group2w1 = new CourseGroup(UUID.randomUUID(), "2W1");

    private final CourseGroup group2w2 = new CourseGroup(UUID.randomUUID(), "2W2");

    private final CourseGroup group2w3 = new CourseGroup(UUID.randomUUID(), "2W3");

    private UUID sectionOfDates;

    private String challengeOfDates;

    private String contentOfDates;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseGroups = (InMemoryCourseGroupsClient) courseGroupsClient;
        courseRestrictions = (InMemoryCourseRestrictionsClient) courseRestrictionsClient;
        courseGroups.reset();
        courseRestrictions.reset();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(invocation -> new StudentLives(invocation.getArgument(0), invocation.getArgument(1), 3, 0));
        sectionOfDates = UUID.randomUUID();
        challengeOfDates = unit(sectionOfDates);
        courseGroups.addGroup(course, group2w1);
        courseGroups.addGroup(course, group2w2);
        courseGroups.addGroup(course, group2w3);
        courseGroups.assign(course, student, group2w1, group2w2);
        enroll();
    }

    @Test
    @DisplayName("una sección con una ventana DATE vencida bloquea con date_restricted")
    void closedWindowBlocksWithDateRestricted() throws Exception {
        courseRestrictions.put(sectionOfDates, dateOnly(Operator.ALL, WINDOW_PAST, WINDOW_PAST.plusYears(1)));

        gate(challengeOfDates).andExpect(status().isOk())
                .andExpect(jsonPath(ELIGIBLE).value(false))
                .andExpect(jsonPath(REASON).value("date_restricted"));
    }

    @Test
    @DisplayName("una sección con una ventana DATE futura todavía bloquea con date_restricted")
    void futureWindowBlocksWithDateRestricted() throws Exception {
        courseRestrictions.put(sectionOfDates, dateOnly(Operator.ANY, WINDOW_FUTURE, null));

        gate(challengeOfDates).andExpect(status().isOk())
                .andExpect(jsonPath(REASON).value("date_restricted"));
    }

    @Test
    @DisplayName("una sección con la ventana DATE abierta habilita el nodo")
    void openWindowAllows() throws Exception {
        courseRestrictions.put(sectionOfDates, dateOnly(Operator.ALL, WINDOW_PAST, WINDOW_FUTURE));

        gate(challengeOfDates).andExpect(status().isOk())
                .andExpect(jsonPath(ELIGIBLE).value(true))
                .andExpect(jsonPath(REASON).value((Object) null));
    }

    @Test
    @DisplayName("un contenido con la ventana DATE cerrada no se puede leer (mismo date_restricted)")
    void closedWindowBlocksReading() throws Exception {
        courseRestrictions.put(sectionOfDates, dateOnly(Operator.ALL, WINDOW_FUTURE, null));

        mvc.perform(post(API + "/nodes/" + contentOfDates + "/read").with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("con ANY, la comisión del alumno alcanza aunque la fecha esté vencida")
    void anyIsSatisfiedByTheGroup() throws Exception {
        courseRestrictions.put(sectionOfDates, new SectionGroupRestriction(Operator.ANY,
                List.of(group2w2.id()), List.of(new DateWindow(WINDOW_PAST, WINDOW_PAST.plusYears(1)))));

        gate(challengeOfDates).andExpect(status().isOk()).andExpect(jsonPath(ELIGIBLE).value(true));
    }

    @Test
    @DisplayName("con ALL, una comisión incumplida gana y responde group_restricted")
    void allWithUnmetGroupBlocksByGroup() throws Exception {
        courseRestrictions.put(sectionOfDates, new SectionGroupRestriction(Operator.ALL,
                List.of(group2w3.id()), List.of(new DateWindow(WINDOW_PAST, WINDOW_FUTURE))));

        gate(challengeOfDates).andExpect(status().isOk()).andExpect(jsonPath(REASON).value("group_restricted"));
    }

    @Test
    @DisplayName("con ALL, una fecha vencida gana y responde date_restricted")
    void allWithUnmetDateBlocksByDate() throws Exception {
        courseRestrictions.put(sectionOfDates, new SectionGroupRestriction(Operator.ALL,
                List.of(group2w1.id()), List.of(new DateWindow(WINDOW_PAST, WINDOW_PAST.plusYears(1)))));

        gate(challengeOfDates).andExpect(status().isOk()).andExpect(jsonPath(REASON).value("date_restricted"));
    }

    private static SectionGroupRestriction dateOnly(Operator operator, LocalDateTime from, LocalDateTime until) {
        return new SectionGroupRestriction(operator, List.of(), List.of(new DateWindow(from, until)));
    }

    private ResultActions gate(String nodeId) throws Exception {
        return mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/nodes/" + nodeId
                + "/eligibility").with(actingAsService()));
    }

    private void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
    }

    /** Crea una unidad anclada a la sección de Courses dada y devuelve el id de su desafío. */
    private String unit(UUID courseSectionId) throws Exception {
        String sectionId = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Unidad\",\"sort_order\":1}");
        SectionEntity section = sections.findById(UUID.fromString(sectionId)).orElseThrow();
        section.setCourseSectionId(courseSectionId);
        sections.save(section);
        contentOfDates = create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"Lectura\",\"sort_order\":1,\"mandatory\":false,"
                        + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}");
        return create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Desafío\",\"sort_order\":2,\"challenge_id\":\""
                        + UUID.randomUUID() + "\"}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private static RequestPostProcessor actingAsService() {
        return request -> {
            request.addHeader("X-Principal-Type", "service");
            request.addHeader("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString());
            request.addHeader("X-Service-Id", "challenge-service");
            request.addHeader("X-Service-Scopes", "roadmap.gate.read");
            return request;
        };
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
