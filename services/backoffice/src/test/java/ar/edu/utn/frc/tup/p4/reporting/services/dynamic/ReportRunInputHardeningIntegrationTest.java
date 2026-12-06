package ar.edu.utn.frc.tup.p4.reporting.services.dynamic;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestConstructor.AutowireMode;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Allow-list and limits of the dynamic report run (US-15, 15-T5) over HTTP
 * against a real PostgreSQL: values outside the enums never reach a query,
 * a hostile course id is only a bind value, and the period and attempt
 * limits answer 422 end to end. The attempt cap is lowered to 3 so the
 * limit can be crossed with a handful of events.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = AutowireMode.ALL)
@Tag("integration")
@DisplayName("Dynamic report run: allow-list, hostile input and limits over HTTP on PostgreSQL (15-T5)")
class ReportRunInputHardeningIntegrationTest {

    private static final String RUN_PATH = "/api/backoffice/reports/run";
    private static final String COURSE_A = "CURS-A";
    private static final String COURSE_B = "CURS-B";
    private static final String COURSE_CAP = "CURS-CAP";
    private static final String PROFESSOR = "b64b8c0b-0ada-53ca-a8cf-066b388eb403";
    private static final String ADMIN = "c0c5941e-b886-5f54-944d-cad965f6909f";
    private static final String MALFORMED = "The request body is missing or malformed";
    private static final String DENIED = "Access denied: insufficient permissions";
    private static final int MAX_FACTS = 3;
    private static final String SEPTEMBER = "\"from\": \"2026-09-01\", \"to\": \"2026-09-30\"";
    private static final String INSIDE_PERIOD = "2026-09-10T15:00:00Z";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Courses service membership: false (fail-closed) unless a test says otherwise. */
    @MockitoBean
    private TeacherMembershipPort teacherMembershipPort;

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;

    ReportRunInputHardeningIntegrationTest(WebApplicationContext webApplicationContext, JdbcTemplate jdbcTemplate) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        registry.add("reporting.dynamic.max-facts", () -> String.valueOf(MAX_FACTS));
    }

    /**
     * Course A has exactly the cap (3 attempts of its students) plus a ghost
     * and a forged attempt that never match its population; course B has 2
     * and course CAP has 4, one over the cap. Loaded through the superuser.
     */
    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        jdbcTemplate.update("DELETE FROM reporting.student_activity_summary");
        registerCourse(COURSE_A);
        registerCourse(COURSE_B);
        registerCourse(COURSE_CAP);
        insertStudent(COURSE_A, "a-1");
        insertStudent(COURSE_A, "a-2");
        insertStudent(COURSE_B, "b-1");
        insertStudent(COURSE_CAP, "cap-1");
        insertAttempt("hard-a-1", COURSE_A, "a-1");
        insertAttempt("hard-a-2", COURSE_A, "a-1");
        insertAttempt("hard-a-3", COURSE_A, "a-2");
        insertAttempt("hard-a-ghost", COURSE_A, "not-in-the-read-model");
        insertAttempt("hard-a-forged", COURSE_A, "b-1");
        insertAttempt("hard-b-1", COURSE_B, "b-1");
        insertAttempt("hard-b-2", COURSE_B, "b-1");
        for (int i = 1; i <= MAX_FACTS + 1; i++) {
            insertAttempt("hard-cap-" + i, COURSE_CAP, "cap-1");
        }
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR,
                TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "{\"config\": {\"metrics\": [\"WEEKLY_ACTIVITY\"], \"group_by\": [\"FOO\"]}}",
        "{\"config\": {\"metrics\": [\"WEEKLY_ACTIVITY\"], "
                + "\"group_by\": [\"WEEK; DROP TABLE reporting.student_activity_summary\"]}}",
        "{\"config\": {\"metrics\": [\"ACTIVE_STUDENTS' OR '1'='1\"]}}",
        "{\"config\": {\"metrics\": [\"weekly_activity\"]}}",
        "{\"config\": {\"metrics\": [\"WEEKLY_ACTIVITY\"], \"risk_levels\": [\"RED' OR 'x'='x\"]}}",
        "{\"config\": {\"metrics\": [\"WEEKLY_ACTIVITY\"], \"group_by\": [\"TEACHER\"]}}",
        "{\"config\": {\"metrics\": [\"WEEKLY_ACTIVITY\"], \"group_by\": [\"STUDENT\"]}}"
    })
    @DisplayName("A metric, dimension or risk level outside the allow-list answers 400 and changes no table")
    void run_valueOutsideTheAllowList_returns400AndTouchesNothing(String body) throws Exception {
        // GIVEN
        long students = count("reporting.student_activity_summary");
        long events = count("reporting.ingested_event");

        // WHEN
        ResultActions result = mockMvc.perform(runAs(ADMIN, "ADMIN", body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(MALFORMED));
        assertEquals(students, count("reporting.student_activity_summary"));
        assertEquals(events, count("reporting.ingested_event"));
    }

    @ParameterizedTest(name = "course_id {0}")
    @ValueSource(strings = {"' OR 1=1 --", "CURS-A' OR 'x'='x", "CURS-A\\\"); DELETE FROM reporting.ingested_event; --"})
    @DisplayName("A hostile course_id is only a value for an ADMIN: 200 with no rows and every table intact")
    void run_hostileCourseIdAsAdmin_isOnlyABindValue(String courseId) throws Exception {
        // GIVEN
        registerCourse(courseId);
        String courseIdJson = "\"" + courseId.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        long students = count("reporting.student_activity_summary");
        long events = count("reporting.ingested_event");

        // WHEN
        ResultActions result = mockMvc.perform(runAs(ADMIN, "ADMIN", weeklyActivity(courseIdJson)));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(0))
                .andExpect(jsonPath("$.total_elements").value(0));
        assertEquals(students, count("reporting.student_activity_summary"));
        assertEquals(events, count("reporting.ingested_event"));
    }

    @Test
    @DisplayName("A hostile course_id is a course the professor does not teach: 403 in ErrorApi")
    void run_hostileCourseIdAsProfessor_returns403() throws Exception {
        // GIVEN
        String body = weeklyActivity("\"CURS-A' OR 'x'='x\"");

        // WHEN
        ResultActions result = mockMvc.perform(runAs(PROFESSOR, "PROFESSOR", body));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(DENIED));
    }

    @Test
    @DisplayName("A course_id of 64 characters, the column, is a valid (empty) report")
    void run_courseIdOfTheColumnLength_returns200() throws Exception {
        // GIVEN
        String body = weeklyActivity("\"" + "C".repeat(64) + "\"");
        registerCourse("C".repeat(64));

        // WHEN
        ResultActions result = mockMvc.perform(runAs(ADMIN, "ADMIN", body));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(0));
    }

    // The field name of these two messages is matched loosely on purpose: it
    // is still camelCase in the validator and will follow AGENTS.md section 8.
    @ParameterizedTest(name = "course_id \"{0}\": {1}")
    @CsvSource(delimiter = '|', value = {
        "'   '|must not be blank",
        "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC|must have at most 64 characters"
    })
    @DisplayName("A blank course_id or one past the column answers 400 in ErrorApi")
    void run_courseIdBlankOrTooLong_returns400(String courseId, String reason) throws Exception {
        // GIVEN
        String body = weeklyActivity("\"" + courseId + "\"");

        // WHEN
        ResultActions result = mockMvc.perform(runAs(ADMIN, "ADMIN", body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString(reason)));
    }

    @ParameterizedTest(name = "{1}")
    @CsvSource(delimiter = '|', value = {
        "\"metrics\": [\"RISK_DISTRIBUTION\"], \"group_by\": [\"COURSE\"]"
                + "|Metric RISK_DISTRIBUTION requires grouping by RISK_LEVEL",
        "\"metrics\": [\"CSAT_SATISFIED_PCT\"], \"group_by\": [\"WEEK\"]"
                + "|Metric CSAT_SATISFIED_PCT cannot be grouped by WEEK",
        "\"metrics\": [\"SURVEY_RESPONSES\"], \"group_by\": [\"CHALLENGE\"]"
                + "|Metric SURVEY_RESPONSES cannot be grouped by CHALLENGE",
        "\"metrics\": [\"CSAT_DETRACTOR_PCT\"], \"group_by\": [\"COURSE\"], \"risk_levels\": [\"RED\"]"
                + "|Metric CSAT_DETRACTOR_PCT cannot be filtered by risk level"
    })
    @DisplayName("A combination the metric does not admit answers 400 naming the rule, before any read")
    void run_forbiddenCombination_returns400(String definition, String reason) throws Exception {
        // GIVEN
        String body = "{\"config\": {\"course_id\": \"" + COURSE_A + "\", " + definition + "}}";

        // WHEN
        ResultActions result = mockMvc.perform(runAs(ADMIN, "ADMIN", body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(reason));
    }

    @Test
    @DisplayName("A period of 181 days answers 422 in ErrorApi")
    void run_periodOneDayOverTheMaximum_returns422() throws Exception {
        // GIVEN: 1 March to 28 August 2026, both included
        String body = "{\"config\": {\"course_id\": \"" + COURSE_A + "\", \"metrics\": [\"WEEKLY_ACTIVITY\"], "
                + "\"from\": \"2026-03-01\", \"to\": \"2026-08-28\"}}";

        // WHEN
        ResultActions result = mockMvc.perform(runAs(ADMIN, "ADMIN", body));

        // THEN
        result.andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.message").value("The period covers 181 days and the maximum is 180"));
    }

    @Test
    @DisplayName("A period of exactly 180 days runs")
    void run_periodOfTheMaximum_returns200() throws Exception {
        // GIVEN: 2 March to 28 August 2026, both included
        String body = "{\"config\": {\"course_id\": \"" + COURSE_A + "\", \"metrics\": [\"WEEKLY_ACTIVITY\"], "
                + "\"from\": \"2026-03-02\", \"to\": \"2026-08-28\"}}";

        // WHEN
        ResultActions result = mockMvc.perform(runAs(ADMIN, "ADMIN", body));

        // THEN
        result.andExpect(status().isOk());
    }

    @Test
    @DisplayName("One attempt over the cap answers 422 in ErrorApi instead of reading without limit")
    void run_attemptsOverTheCap_returns422() throws Exception {
        // GIVEN: course CAP has 4 attempts and the cap is 3
        String body = weeklyActivity("\"" + COURSE_CAP + "\"");

        // WHEN
        ResultActions result = mockMvc.perform(runAs(ADMIN, "ADMIN", body));

        // THEN
        result.andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message")
                        .value("The report covers more than 3 attempts; narrow its period or its course"));
    }

    @Test
    @DisplayName("Attempts outside the scope never count against the cap: course A at exactly the cap runs")
    void run_attemptsOfOtherCoursesAndGhosts_doNotCountAgainstTheCap() throws Exception {
        // GIVEN: A has 3 matching attempts, plus a ghost and a forged one; B and CAP have 6 more
        String body = weeklyActivity("\"" + COURSE_A + "\"");

        // WHEN
        ResultActions result = mockMvc.perform(runAs(PROFESSOR, "PROFESSOR", body));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.rows[0].values.WEEKLY_ACTIVITY").value(MAX_FACTS));
    }

    private static String weeklyActivity(String courseJson) {
        return "{\"config\": {\"course_id\": " + courseJson + ", \"metrics\": [\"WEEKLY_ACTIVITY\"], "
                + "\"group_by\": [\"COURSE\"], " + SEPTEMBER + "}}";
    }

    private long count(String table) {
        Long rows = jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Long.class);
        return rows == null ? 0 : rows;
    }

    private static MockHttpServletRequestBuilder runAs(String userId, String roles, String body) {
        return post(RUN_PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", userId)
                .header("X-User-Roles", roles)
                .header(OrganizationContext.ORGANIZATION_HEADER,
                        TestOrganizations.ORGANIZATION_ID.toString());
    }

    private void registerCourse(String courseId) {
        jdbcTemplate.update("INSERT INTO reporting.course_organization (course_id, organization_id) "
                        + "VALUES (?, ?) ON CONFLICT (course_id) DO NOTHING",
                courseId, TestOrganizations.ORGANIZATION_ID);
    }

    private void insertStudent(String courseId, String studentId) {
        jdbcTemplate.update("INSERT INTO reporting.student_activity_summary "
                        + "(organization_id, course_id, student_id, attempts, passed, failed, risk_level) VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, 0, 0, 0, 'GREEN')",
                courseId, studentId);
    }

    // ingested_event is append-only (a trigger rejects DELETE): the events are
    // loaded once per container and every later load is a no-op.
    private void insertAttempt(String eventId, String courseId, String studentId) {
        String payload = "{\"id_course\": \"%s\", \"id_user\": \"%s\", \"result\": {\"status\": \"APPROVED\"}}"
                .formatted(courseId, studentId);
        jdbcTemplate.update("INSERT INTO reporting.ingested_event "
                        + "(organization_id, event_id, source_team, topic, event_type, producer, occurred_at, payload) "
                        + "VALUES (?, ?, 'T03', 'challenges.events', 'CHALLENGE_COMPLETED', 'challenges-service', "
                        + "?::timestamptz, ?::jsonb) ON CONFLICT (organization_id, topic, event_id) DO NOTHING",
                TestOrganizations.ORGANIZATION_ID, eventId, INSIDE_PERIOD, payload);
    }
}
