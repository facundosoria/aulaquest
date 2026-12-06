package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ManualAlertRecipients;
import ar.edu.utn.frc.tup.p4.reporting.services.ManualAlertService;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Manual alerts end to end on PostgreSQL with the real Flyway schema (V46): POST and GET
 * /reports/alerts/manual, the notices and outbox events written in the same transaction, the
 * Idempotency-Key replay, the course scope of a professor, the rollback when the outbox fails
 * and the row level security of manual_alert under a non-superuser role.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("Manual alerts on PostgreSQL (#11865)")
class ManualAlertIntegrationTest {

    private static final String COURSE = "CURS-MANUAL-1";
    private static final String OTHER_COURSE = "CURS-MANUAL-2";
    private static final String ADMIN_ID = "af15c884-3aba-55ec-ac16-27755aa11aae";
    private static final String PROFESSOR_ID = "2dee52ed-8b71-5a43-be09-bdbdf8f209f9";
    private static final String URL = "/api/backoffice/reports/alerts/manual";
    private static final String NOTICE_EVENT = "MANUAL_STUDENT_NOTICE_REQUESTED";
    private static final String APP_ROLE = "manual_alert_app_it";
    private static final String FORBIDDEN_MESSAGE = "Access denied: insufficient permissions";
    private static final String MESSAGE = "El recuperatorio es el lunes a las 18.";
    private static final String REJECT_CONSTRAINT = "ck_it_reject_second_manual_notice";
    private static final String KEY_REUSED_MESSAGE = "The Idempotency-Key was already used with a different request";

    private static final UUID STUDENT_A = UUID.fromString("aaaaaaaa-1111-4111-8111-111111111111");
    private static final UUID STUDENT_B = UUID.fromString("bbbbbbbb-2222-4222-8222-222222222222");
    private static final UUID STUDENT_OUTSIDE = UUID.fromString("cccccccc-3333-4333-8333-333333333333");

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    @MockitoBean
    private TeacherMembershipPort teacherMembershipPort;

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;
    private final ManualAlertService manualAlertService;
    private final TransactionTemplate writeTransaction;

    private MockMvc mockMvc;

    ManualAlertIntegrationTest(final WebApplicationContext webApplicationContext,
                               final JdbcTemplate jdbcTemplate,
                               final ManualAlertService manualAlertService,
                               final PlatformTransactionManager transactionManager) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
        this.manualAlertService = manualAlertService;
        this.writeTransaction = new TransactionTemplate(transactionManager);
    }

    @DynamicPropertySource
    static void registerPostgres(final DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        registry.add("reporting.projection.enabled", () -> "false");
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        jdbcTemplate.update("DELETE FROM administration.outbox_message WHERE event_type = ?", NOTICE_EVENT);
        jdbcTemplate.update("DELETE FROM reporting.notice_dispatch");
        jdbcTemplate.update("DELETE FROM reporting.manual_alert");
        jdbcTemplate.update("DELETE FROM reporting.cohort_roster");
        for (final String course : List.of(COURSE, OTHER_COURSE, "CURS-EMPTY")) {
            jdbcTemplate.update("INSERT INTO reporting.course_organization (course_id, organization_id) "
                    + "VALUES (?, ?) ON CONFLICT (course_id) DO NOTHING", course,
                    TestOrganizations.ORGANIZATION_ID);
        }

        enroll(COURSE, STUDENT_A);
        enroll(COURSE, STUDENT_B);
        enroll(OTHER_COURSE, STUDENT_OUTSIDE);

        when(teacherMembershipPort.isMember(anyString(), anyString(), anyString())).thenReturn(false);
        when(teacherMembershipPort.isMember(eq(COURSE), eq(PROFESSOR_ID), anyString())).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("ADMIN to the whole course: 201, the alert row, one notice and one outbox event per student")
    void createManualAlert_adminWholeCourse_storesTheAlertNoticesAndOutbox() throws Exception {
        // GIVEN
        final String body = body(COURSE, "ALL_COURSE", List.of());

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID)
                .header("Idempotency-Key", "key-all").content(body));

        // THEN the response describes the alert in snake_case
        final MvcResult created = result.andExpect(status().isCreated())
                .andExpect(jsonPath("$.course_id").value(COURSE))
                .andExpect(jsonPath("$.title").value("Recuperatorio"))
                .andExpect(jsonPath("$.message").value(MESSAGE))
                .andExpect(jsonPath("$.recipients").value("ALL_COURSE"))
                .andExpect(jsonPath("$.notices_count").value(2))
                .andExpect(jsonPath("$.created_by").value(ADMIN_ID))
                .andExpect(jsonPath("$.created_at").isNotEmpty())
                .andExpect(jsonPath("$.replayed").value(false))
                .andReturn();
        final String alertId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        // AND the alert row is stored once
        final Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT course_id, title, message, recipients, notices_count FROM reporting.manual_alert WHERE id = ?::uuid",
                alertId);
        assertEquals(COURSE, row.get("course_id"));
        assertEquals("ALL_COURSE", row.get("recipients"));
        assertEquals(2, row.get("notices_count"));

        // AND each enrolled student got the message, never the title
        final List<Map<String, Object>> notices = jdbcTemplate.queryForList(
                "SELECT idempotency_key, student_id, reason FROM reporting.notice_dispatch ORDER BY idempotency_key");
        assertThat(notices).extracting(notice -> notice.get("idempotency_key")).containsExactly(
                "manual-alert-" + alertId + "-student-" + STUDENT_A,
                "manual-alert-" + alertId + "-student-" + STUDENT_B);
        assertThat(notices).allSatisfy(notice -> assertEquals(MESSAGE, notice.get("reason")));

        // AND the same transaction queued one event per student, keyed by the student
        assertThat(jdbcTemplate.queryForList(
                "SELECT param_key FROM administration.outbox_message WHERE event_type = ? ORDER BY param_key",
                String.class, NOTICE_EVENT)).containsExactly(STUDENT_A.toString(), STUDENT_B.toString());
    }

    @Test
    @DisplayName("PROFESSOR of the course to chosen students: 201 and one notice per chosen student")
    void createManualAlert_professorSelectedStudents_notifiesOnlyThem() throws Exception {
        // GIVEN
        final String body = body(COURSE, "SELECTED", List.of(STUDENT_B));

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(URL), "PROFESSOR", PROFESSOR_ID)
                .header("Idempotency-Key", "key-selected").content(body));

        // THEN
        result.andExpect(status().isCreated())
                .andExpect(jsonPath("$.recipients").value("SELECTED"))
                .andExpect(jsonPath("$.notices_count").value(1))
                .andExpect(jsonPath("$.created_by").value(PROFESSOR_ID));
        assertEquals(List.of(STUDENT_B), jdbcTemplate.queryForList(
                "SELECT student_id FROM reporting.notice_dispatch", UUID.class));
        assertEquals(1, countNoticeEvents());
    }

    @Test
    @DisplayName("The same Idempotency-Key again: 200, replayed, and nothing new is stored or sent")
    void createManualAlert_repeatedKey_replaysWithoutNewNotices() throws Exception {
        // GIVEN
        final String body = body(COURSE, "ALL_COURSE", List.of());
        final MvcResult first = mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID)
                        .header("Idempotency-Key", "key-replay").content(body))
                .andExpect(status().isCreated())
                .andReturn();
        final String alertId = JsonPath.read(first.getResponse().getContentAsString(), "$.id");

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID)
                .header("Idempotency-Key", "key-replay").content(body));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(alertId))
                .andExpect(jsonPath("$.replayed").value(true));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.manual_alert", Integer.class));
        assertEquals(2, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.notice_dispatch", Integer.class));
        assertEquals(2, countNoticeEvents());
    }

    @Test
    @DisplayName("The same Idempotency-Key with an edited message: 409 ErrorApi and nothing new is sent")
    void createManualAlert_repeatedKeyEditedMessage_returns409() throws Exception {
        // GIVEN
        mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID).header("Idempotency-Key", "key-edited")
                .content(body(COURSE, "ALL_COURSE", List.of()))).andExpect(status().isCreated());
        final String edited = body(COURSE, "ALL_COURSE", List.of()).replace(MESSAGE, "El recuperatorio pasa al martes.");

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID)
                .header("Idempotency-Key", "key-edited").content(edited));

        // THEN
        result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value(KEY_REUSED_MESSAGE));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.manual_alert", Integer.class));
        assertEquals(2, countNoticeEvents());
    }

    @Test
    @DisplayName("A PROFESSOR reusing a key in another course they teach: 409, the first alert is not revealed")
    void createManualAlert_professorReusesKeyInAnotherCourse_returns409() throws Exception {
        // GIVEN the professor teaches both courses and already used the key in the first one
        when(teacherMembershipPort.isMember(eq(OTHER_COURSE), eq(PROFESSOR_ID), anyString())).thenReturn(true);
        mockMvc.perform(asUser(post(URL), "PROFESSOR", PROFESSOR_ID).header("Idempotency-Key", "key-two-courses")
                .content(body(COURSE, "ALL_COURSE", List.of()))).andExpect(status().isCreated());

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(URL), "PROFESSOR", PROFESSOR_ID)
                .header("Idempotency-Key", "key-two-courses").content(body(OTHER_COURSE, "ALL_COURSE", List.of())));

        // THEN
        result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(KEY_REUSED_MESSAGE))
                .andExpect(jsonPath("$.course_id").doesNotExist())
                .andExpect(jsonPath("$.created_by").doesNotExist());
        assertEquals(List.of(COURSE), jdbcTemplate.queryForList(
                "SELECT course_id FROM reporting.manual_alert", String.class));
    }

    @Test
    @DisplayName("Two authors with the same generic key: each one gets their own alert")
    void createManualAlert_sameKeyByTwoAuthors_createsBothAlerts() throws Exception {
        // GIVEN
        mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID).header("Idempotency-Key", "key-1")
                .content(body(COURSE, "ALL_COURSE", List.of()))).andExpect(status().isCreated());

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(URL), "PROFESSOR", PROFESSOR_ID)
                .header("Idempotency-Key", "key-1").content(body(COURSE, "SELECTED", List.of(STUDENT_A))));

        // THEN
        result.andExpect(status().isCreated())
                .andExpect(jsonPath("$.created_by").value(PROFESSOR_ID))
                .andExpect(jsonPath("$.replayed").value(false));
        assertEquals(2, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.manual_alert", Integer.class));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
        "blank title|{\"course_id\": \"CURS-MANUAL-1\", \"title\": \"  \", \"message\": \"Aviso\", "
                + "\"recipients\": \"ALL_COURSE\"}|title is mandatory",
        "missing course_id|{\"title\": \"Aviso\", \"message\": \"Aviso\", \"recipients\": \"ALL_COURSE\"}"
                + "|course_id is mandatory",
        "missing recipients|{\"course_id\": \"CURS-MANUAL-1\", \"title\": \"Aviso\", \"message\": \"Aviso\"}"
                + "|recipients is mandatory",
        "unknown recipients|{\"course_id\": \"CURS-MANUAL-1\", \"title\": \"Aviso\", \"message\": \"Aviso\", "
                + "\"recipients\": \"EVERYONE\"}|The request body is missing or malformed",
        "null student id|{\"course_id\": \"CURS-MANUAL-1\", \"title\": \"Aviso\", \"message\": \"Aviso\", "
                + "\"recipients\": \"SELECTED\", \"student_ids\": [null]}|student_ids must not contain null values",
        "SELECTED without students|{\"course_id\": \"CURS-MANUAL-1\", \"title\": \"Aviso\", \"message\": \"Aviso\", "
                + "\"recipients\": \"SELECTED\", \"student_ids\": []}"
                + "|student_ids must name at least one student when recipients is SELECTED",
        "ALL_COURSE with students|{\"course_id\": \"CURS-MANUAL-1\", \"title\": \"Aviso\", \"message\": \"Aviso\", "
                + "\"recipients\": \"ALL_COURSE\", \"student_ids\": [\"aaaaaaaa-1111-4111-8111-111111111111\"]}"
                + "|student_ids must be empty when recipients is ALL_COURSE",
        "course with no students|{\"course_id\": \"CURS-EMPTY\", \"title\": \"Aviso\", \"message\": \"Aviso\", "
                + "\"recipients\": \"ALL_COURSE\"}|Course CURS-EMPTY has no enrolled students to notify"
    })
    @DisplayName("An invalid body: 400 ErrorApi naming the problem, and nothing stored")
    void createManualAlert_invalidBody_returns400(final String scenario, final String body, final String message)
            throws Exception {
        // GIVEN
        final MockHttpServletRequestBuilder request = asUser(post(URL), "ADMIN", ADMIN_ID)
                .header("Idempotency-Key", "key-invalid").content(body);

        // WHEN
        final ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString(message)));
        assertNothingStored();
    }

    @Test
    @DisplayName("Without the Gateway identity headers: 401 ErrorApi and nothing stored")
    void createManualAlert_withoutIdentity_returns401() throws Exception {
        // GIVEN
        final MockHttpServletRequestBuilder request = post(URL).contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", "key-anonymous").content(body(COURSE, "ALL_COURSE", List.of()));

        // WHEN
        final ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Missing or invalid credentials"));
        assertNothingStored();
    }

    @Test
    @DisplayName("A PROFESSOR on a course they do not teach: 403 and nothing stored")
    void createManualAlert_professorForeignCourse_returns403() throws Exception {
        // GIVEN
        final String body = body(OTHER_COURSE, "ALL_COURSE", List.of());

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(URL), "PROFESSOR", PROFESSOR_ID)
                .header("Idempotency-Key", "key-foreign").content(body));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(FORBIDDEN_MESSAGE));
        assertNothingStored();
    }

    @Test
    @DisplayName("A chosen student from another course: 400 with ErrorApi and nothing stored")
    void createManualAlert_studentOutsideTheCourse_returns400() throws Exception {
        // GIVEN
        final String body = body(COURSE, "SELECTED", List.of(STUDENT_A, STUDENT_OUTSIDE));

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID)
                .header("Idempotency-Key", "key-outside").content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message")
                        .value("Student " + STUDENT_OUTSIDE + " is not enrolled in course " + COURSE));
        assertNothingStored();
    }

    @Test
    @DisplayName("Without Idempotency-Key: 400 and nothing stored")
    void createManualAlert_withoutIdempotencyKey_returns400() throws Exception {
        // GIVEN
        final String body = body(COURSE, "ALL_COURSE", List.of());

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID).content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Missing required header Idempotency-Key"));
        assertNothingStored();
    }

    @Test
    @DisplayName("A message over 450 characters: 400 naming the field as it travels")
    void createManualAlert_messageTooLong_returns400() throws Exception {
        // GIVEN
        final String body = "{\"course_id\": \"" + COURSE + "\", \"title\": \"Aviso\", "
                + "\"message\": \"" + "m".repeat(451) + "\", \"recipients\": \"ALL_COURSE\"}";

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID)
                .header("Idempotency-Key", "key-long").content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("message must contain at most 450 characters")));
        assertNothingStored();
    }

    @Test
    @DisplayName("When the outbox fails on the second notice, the alert and the first notice roll back")
    void createManualAlert_outboxFailsMidway_rollsBackEverything() throws Exception {
        // GIVEN the database accepts the first student's event and rejects the second one
        jdbcTemplate.execute("ALTER TABLE administration.outbox_message ADD CONSTRAINT " + REJECT_CONSTRAINT
                + " CHECK (event_type <> '" + NOTICE_EVENT + "' OR param_key <> '" + STUDENT_B + "')");
        final String body = body(COURSE, "ALL_COURSE", List.of());

        // WHEN
        final ResultActions result;
        try {
            result = mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID)
                    .header("Idempotency-Key", "key-rollback").content(body));
        } finally {
            jdbcTemplate.execute("ALTER TABLE administration.outbox_message DROP CONSTRAINT " + REJECT_CONSTRAINT);
        }

        // THEN nothing survives: no alert, no notice, no event
        result.andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.message").value("An internal server error occurred"));
        assertNothingStored();
    }

    @Test
    @DisplayName("GET: a PROFESSOR lists their course newest first; another course or no course is a 403")
    void getManualAlerts_professor_listsOnlyTheirCourse() throws Exception {
        // GIVEN two alerts in the course, created one after the other, and one in another course
        mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID).header("Idempotency-Key", "key-list-1")
                .content(body(COURSE, "ALL_COURSE", List.of()))).andExpect(status().isCreated());
        mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID).header("Idempotency-Key", "key-list-2")
                .content(body(OTHER_COURSE, "ALL_COURSE", List.of()))).andExpect(status().isCreated());
        mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID).header("Idempotency-Key", "key-list-3")
                .content(body(COURSE, "SELECTED", List.of(STUDENT_A)))).andExpect(status().isCreated());

        // WHEN
        final ResultActions ownCourse = mockMvc.perform(asUser(get(URL), "PROFESSOR", PROFESSOR_ID)
                .param("courseId", COURSE));
        final ResultActions foreignCourse = mockMvc.perform(asUser(get(URL), "PROFESSOR", PROFESSOR_ID)
                .param("courseId", OTHER_COURSE));
        final ResultActions noCourse = mockMvc.perform(asUser(get(URL), "PROFESSOR", PROFESSOR_ID));

        // THEN the newest alert comes first
        ownCourse.andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].recipients").value("SELECTED"))
                .andExpect(jsonPath("$[1].recipients").value("ALL_COURSE"))
                .andExpect(jsonPath("$[*].course_id").value(everyItem(equalTo(COURSE))));
        foreignCourse.andExpect(status().isForbidden()).andExpect(jsonPath("$.message").value(FORBIDDEN_MESSAGE));
        noCourse.andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET as ADMIN: one course with courseId, every course without it")
    void getManualAlerts_admin_listsOneCourseOrThePlatform() throws Exception {
        // GIVEN
        mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID).header("Idempotency-Key", "key-admin-1")
                .content(body(COURSE, "ALL_COURSE", List.of()))).andExpect(status().isCreated());
        mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID).header("Idempotency-Key", "key-admin-2")
                .content(body(OTHER_COURSE, "ALL_COURSE", List.of()))).andExpect(status().isCreated());

        // WHEN
        final ResultActions oneCourse = mockMvc.perform(asUser(get(URL), "ADMIN", ADMIN_ID)
                .param("courseId", OTHER_COURSE));
        final ResultActions platform = mockMvc.perform(asUser(get(URL), "ADMIN", ADMIN_ID));

        // THEN
        oneCourse.andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].course_id").value(OTHER_COURSE));
        platform.andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].course_id").value(OTHER_COURSE));
    }

    @ParameterizedTest(name = "{0} gets 403")
    @ValueSource(strings = {"STUDENT", "GESTOR"})
    @DisplayName("Roles other than ADMIN and PROFESSOR cannot create manual alerts")
    void createManualAlert_otherRoles_returns403(final String role) throws Exception {
        // GIVEN
        final String body = body(COURSE, "ALL_COURSE", List.of());

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(URL), role, "usr-" + role)
                .header("Idempotency-Key", "key-" + role).content(body));

        // THEN
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.message").value(FORBIDDEN_MESSAGE));
        assertNothingStored();
    }

    @Test
    @DisplayName("Under row level security as a non-superuser role the scope is applied before writing")
    void create_underRowLevelSecurityAsApplicationRole_storesTheAlert() {
        // GIVEN an unprivileged role, so FORCE ROW LEVEL SECURITY applies as in a non-superuser deployment
        createApplicationRole();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                PROFESSOR_ID, null, List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR"))));
        final MockHttpServletRequest gatewayRequest = new MockHttpServletRequest();
        gatewayRequest.addHeader("X-Principal-Type", "user");
        gatewayRequest.addHeader("X-User-Id", PROFESSOR_ID);
        gatewayRequest.addHeader("X-User-Roles", "PROFESSOR");
        gatewayRequest.addHeader(OrganizationContext.ORGANIZATION_HEADER,
                TestOrganizations.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(gatewayRequest));
        final ManualAlertRequestDto request = ManualAlertRequestDto.builder()
                .courseId(COURSE).title("Recuperatorio").message(MESSAGE)
                .recipients(ManualAlertRecipients.ALL_COURSE).build();

        // WHEN
        final ManualAlertResponseDto response = writeTransaction.execute(status -> {
            jdbcTemplate.execute("SET LOCAL ROLE " + APP_ROLE);
            return manualAlertService.create(request, "key-rls");
        });
        RequestContextHolder.resetRequestAttributes();

        // THEN
        assertNotNull(response);
        assertEquals(2, response.getNoticesCount());
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.manual_alert", Integer.class));
    }

    @Test
    @DisplayName("Under row level security a course scope neither reads nor writes alerts of another course")
    void manualAlert_underRowLevelSecurity_isolatesTheCourses() throws Exception {
        // GIVEN one alert in each course, stored as the superuser of the container
        mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID).header("Idempotency-Key", "key-rls-a")
                .content(body(COURSE, "ALL_COURSE", List.of()))).andExpect(status().isCreated());
        mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID).header("Idempotency-Key", "key-rls-b")
                .content(body(OTHER_COURSE, "ALL_COURSE", List.of()))).andExpect(status().isCreated());
        createApplicationRole();

        // WHEN the application role reads with the scope of the first course
        final List<String> visible = writeTransaction.execute(status -> {
            enterCourseScopeAsApplicationRole(COURSE);
            return jdbcTemplate.queryForList("SELECT course_id FROM reporting.manual_alert", String.class);
        });

        // THEN it sees only that course, and cannot store an alert of the other one
        assertEquals(List.of(COURSE), visible);
        final DataAccessException denied = assertThrows(DataAccessException.class,
                () -> writeTransaction.executeWithoutResult(status -> {
                    enterCourseScopeAsApplicationRole(COURSE);
                    jdbcTemplate.update("INSERT INTO reporting.manual_alert (id, idempotency_key, organization_id, "
                            + "course_id, title, message, recipients, notices_count, created_by, created_at, "
                            + "request_hash) VALUES (gen_random_uuid(), 'key-rls-c', ?, ?, 'Aviso', 'Aviso', "
                            + "'ALL_COURSE', 1, ?, now(), ?)",
                            TestOrganizations.ORGANIZATION_ID, OTHER_COURSE, ADMIN_ID, "0".repeat(64));
                }));
        assertThat(denied.getMostSpecificCause().getMessage()).contains("row-level security");
        assertEquals(2, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.manual_alert", Integer.class));
    }

    @Test
    @DisplayName("An ADMIN of another organization lists none of the manual alerts of this one")
    void getManualAlerts_adminOfAnotherOrganization_listsNothing() throws Exception {
        // GIVEN an alert of the first organization
        mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID).header("Idempotency-Key", "key-org-a")
                .content(body(COURSE, "ALL_COURSE", List.of()))).andExpect(status().isCreated());

        // WHEN an ADMIN of another organization lists the platform scope
        final ResultActions otherOrganization = mockMvc.perform(get(URL)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", ADMIN_ID)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.OTHER_ORGANIZATION_ID.toString())
                .header("X-User-Roles", "ADMIN"));

        // THEN the explicit organization filter hides it even where row level security does not apply
        otherOrganization.andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    @DisplayName("Under row level security the platform scope of one organization never reads the alerts of another")
    void manualAlert_underRowLevelSecurity_isolatesTheOrganizations() {
        // GIVEN an alert of each organization, stored as the superuser of the container
        insertAlertOf(TestOrganizations.ORGANIZATION_ID, COURSE, "key-rls-org-a");
        insertAlertOf(TestOrganizations.OTHER_ORGANIZATION_ID, OTHER_COURSE, "key-rls-org-b");
        createApplicationRole();

        // WHEN the application role reads with the all-courses scope of the first organization
        final List<String> visible = writeTransaction.execute(status -> {
            enterCourseScopeAsApplicationRole("ALL");
            return jdbcTemplate.queryForList("SELECT idempotency_key FROM reporting.manual_alert", String.class);
        });

        // THEN only the alert of that organization is visible
        assertEquals(List.of("key-rls-org-a"), visible);
    }

    @Test
    @DisplayName("ADMIN deletes a manual alert: 204, the record and its notices stay, and it leaves every list")
    void deleteManualAlert_admin_keepsRecordAndNoticesAndHidesItFromLists() throws Exception {
        // GIVEN
        final String body = body(COURSE, "ALL_COURSE", List.of());
        final MvcResult created = mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID)
                        .header("Idempotency-Key", "key-delete").content(body))
                .andExpect(status().isCreated())
                .andReturn();
        final String alertId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        // WHEN
        mockMvc.perform(asUser(delete(URL + "/" + alertId), "ADMIN", ADMIN_ID))
                .andExpect(status().isNoContent());

        // THEN the row is only marked, the notices already sent are not retracted
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT deleted_at FROM reporting.manual_alert WHERE id = ?::uuid", Object.class, alertId));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.manual_alert", Integer.class));
        assertEquals(2, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.notice_dispatch", Integer.class));
        assertEquals(2, countNoticeEvents());

        // AND the alert leaves the list, the paged history and the summary counter
        mockMvc.perform(asUser(get(URL), "ADMIN", ADMIN_ID).param("courseId", COURSE))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(asUser(get(URL + "/page"), "ADMIN", ADMIN_ID))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(0));
        mockMvc.perform(asUser(get("/api/backoffice/reports/alerts/summary"), "ADMIN", ADMIN_ID))
                .andExpect(status().isOk()).andExpect(jsonPath("$.manual_alerts").value(0));

        // AND deleting it again is a 404
        mockMvc.perform(asUser(delete("/api/reports/alerts/manual/" + alertId), "ADMIN", ADMIN_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BACKOFFICE_ALERT_NOT_FOUND"));
    }

    @Test
    @DisplayName("A retry with the key of a deleted alert replays it and never sends the notices again")
    void createManualAlert_keyOfDeletedAlert_replaysWithoutNewNotices() throws Exception {
        // GIVEN
        final String body = body(COURSE, "ALL_COURSE", List.of());
        final MvcResult created = mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID)
                        .header("Idempotency-Key", "key-deleted-replay").content(body))
                .andExpect(status().isCreated())
                .andReturn();
        final String alertId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        mockMvc.perform(asUser(delete(URL + "/" + alertId), "ADMIN", ADMIN_ID))
                .andExpect(status().isNoContent());

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(URL), "ADMIN", ADMIN_ID)
                .header("Idempotency-Key", "key-deleted-replay").content(body));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(alertId))
                .andExpect(jsonPath("$.replayed").value(true));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.manual_alert", Integer.class));
        assertEquals(2, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.notice_dispatch", Integer.class));
        assertEquals(2, countNoticeEvents());
    }

    @Test
    @DisplayName("ADMIN of another organization: 404 and the alert stays listed")
    void deleteManualAlert_otherOrganization_returns404AndKeepsIt() throws Exception {
        // GIVEN
        insertAlertOf(TestOrganizations.OTHER_ORGANIZATION_ID, OTHER_COURSE, "key-foreign-delete");
        final UUID foreign = jdbcTemplate.queryForObject(
                "SELECT id FROM reporting.manual_alert WHERE idempotency_key = 'key-foreign-delete'", UUID.class);

        // WHEN / THEN
        mockMvc.perform(asUser(delete(URL + "/" + foreign), "ADMIN", ADMIN_ID))
                .andExpect(status().isNotFound());
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM reporting.manual_alert WHERE deleted_at IS NOT NULL", Integer.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "GESTOR", "STUDENT"})
    @DisplayName("Only an ADMIN deletes: any other role gets 403 and the alert stays listed")
    void deleteManualAlert_nonAdmin_returns403(final String role) throws Exception {
        // GIVEN
        insertAlertOf(TestOrganizations.ORGANIZATION_ID, COURSE, "key-forbidden-delete");
        final UUID alert = jdbcTemplate.queryForObject(
                "SELECT id FROM reporting.manual_alert WHERE idempotency_key = 'key-forbidden-delete'", UUID.class);

        // WHEN / THEN
        mockMvc.perform(asUser(delete(URL + "/" + alert), role, PROFESSOR_ID))
                .andExpect(status().isForbidden());
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM reporting.manual_alert WHERE deleted_at IS NOT NULL", Integer.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {URL, "/api/reports/alerts/manual"})
    @DisplayName("A malformed id is a 400 on both prefixes")
    void deleteManualAlert_invalidUuid_returns400(final String prefix) throws Exception {
        // GIVEN / WHEN / THEN
        mockMvc.perform(asUser(delete(prefix + "/not-a-uuid"), "ADMIN", ADMIN_ID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    @DisplayName("Without identity the delete is a 401")
    void deleteManualAlert_withoutIdentity_returns401() throws Exception {
        // GIVEN / WHEN / THEN
        mockMvc.perform(delete(URL + "/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
    }

    private void insertAlertOf(final UUID organizationId, final String courseId, final String key) {
        jdbcTemplate.update("INSERT INTO reporting.manual_alert (id, idempotency_key, organization_id, course_id, "
                + "title, message, recipients, notices_count, created_by, created_at, request_hash) VALUES "
                + "(gen_random_uuid(), ?, ?, ?, 'Aviso', 'Aviso', 'ALL_COURSE', 1, ?, now(), ?)",
                key, organizationId, courseId, ADMIN_ID, "1".repeat(64));
    }

    private void enterCourseScopeAsApplicationRole(final String courseId) {
        jdbcTemplate.execute("SET LOCAL ROLE " + APP_ROLE);
        jdbcTemplate.queryForObject("SELECT set_config('app.current_course', ?, true)", String.class, courseId);
        jdbcTemplate.queryForObject("SELECT set_config('app.current_organization', ?, true)", String.class,
                TestOrganizations.ORGANIZATION_ID.toString());
    }

    private static MockHttpServletRequestBuilder asUser(final MockHttpServletRequestBuilder builder,
                                                        final String role,
                                                        final String userId) {
        return builder
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", userId)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", role);
    }

    private static String body(final String courseId, final String recipients, final List<UUID> studentIds) {
        final String ids = studentIds.stream().map(id -> "\"" + id + "\"").reduce((a, b) -> a + ", " + b).orElse("");
        return "{\"course_id\": \"" + courseId + "\", \"title\": \"  Recuperatorio  \", "
                + "\"message\": \"  " + MESSAGE + "  \", \"recipients\": \"" + recipients + "\", "
                + "\"student_ids\": [" + ids + "]}";
    }

    private void enroll(final String courseId, final UUID studentId) {
        jdbcTemplate.update("INSERT INTO reporting.cohort_roster (organization_id, course_id, student_id, enrolled_at) VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, now())",
                courseId, studentId.toString());
    }

    private int countNoticeEvents() {
        final Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM administration.outbox_message WHERE event_type = ?", Integer.class, NOTICE_EVENT);
        return count == null ? 0 : count;
    }

    private void assertNothingStored() {
        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.manual_alert", Integer.class));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.notice_dispatch", Integer.class));
        assertEquals(0, countNoticeEvents());
    }

    private void createApplicationRole() {
        jdbcTemplate.execute("DO $$ BEGIN "
                + "IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '" + APP_ROLE + "') THEN "
                + "CREATE ROLE " + APP_ROLE + " NOLOGIN NOSUPERUSER NOBYPASSRLS; "
                + "END IF; END $$");
        jdbcTemplate.execute("GRANT USAGE ON SCHEMA reporting, administration TO " + APP_ROLE);
        jdbcTemplate.execute("GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES "
                + "IN SCHEMA reporting, administration TO " + APP_ROLE);
    }
}
