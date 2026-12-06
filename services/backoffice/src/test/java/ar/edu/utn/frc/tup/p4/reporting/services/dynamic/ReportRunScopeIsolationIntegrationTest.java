package ar.edu.utn.frc.tup.p4.reporting.services.dynamic;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.MetricAvailability;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetricInfoDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportTemplateDto;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportMetricCatalogService;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportTemplateService;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportAccessProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import com.jayway.jsonpath.JsonPath;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestConstructor.AutowireMode;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Security of the dynamic report run (US-15, 15-T5) seen from outside, over
 * HTTP and the real Gateway filter, on a PostgreSQL with the policies of V20.
 * It covers what the engine tests prove only below the controller: the scope
 * of each role, a scope that never outlives its run on a pooled connection,
 * the events table without RLS, no comparison between courses or students,
 * and the survey metrics, which stay hidden below PAR-18.
 * The pool has a single connection, so every run reuses the previous one.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = AutowireMode.ALL)
@Tag("integration")
@DisplayName("Dynamic report run: scope isolation, anti-comparison and survey anonymity over HTTP (15-T5)")
class ReportRunScopeIsolationIntegrationTest {

    private static final String RUN_PATH = "/api/backoffice/reports/run";
    private static final String COURSE_A = "CURS-A";
    private static final String COURSE_B = "CURS-B";
    private static final String COURSE_C = "CURS-C";
    private static final String PROFESSOR = "b64b8c0b-0ada-53ca-a8cf-066b388eb403";
    private static final String ADMIN = "c0c5941e-b886-5f54-944d-cad965f6909f";
    private static final String DENIED = "Access denied: insufficient permissions";
    private static final String STUDENT_PREFIX = "student-secret-";
    private static final LocalDate FROM = LocalDate.of(2026, 9, 1);
    private static final LocalDate TO = LocalDate.of(2026, 9, 30);
    private static final String FIRST_WEEK = "2026-09-08T15:00:00Z";
    private static final String SECOND_WEEK = "2026-09-16T15:00:00Z";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Courses service membership: false (fail-closed) unless a test says otherwise. */
    @MockitoBean
    private TeacherMembershipPort teacherMembershipPort;

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;
    private final ReportTemplateService reportTemplateService;
    private final ReportMetricCatalogService reportMetricCatalogService;
    private final DataSource dataSource;
    private final TransactionTemplate transactionTemplate;
    private final ReportAccessProperties reportAccessProperties;

    private MockMvc mockMvc;

    /** State of the T02 contract before a test changes it, restored after it. */
    private String t02ContractStatus;

    ReportRunScopeIsolationIntegrationTest(WebApplicationContext webApplicationContext, JdbcTemplate jdbcTemplate,
                                           ReportTemplateService reportTemplateService,
                                           ReportMetricCatalogService reportMetricCatalogService,
                                           DataSource dataSource, PlatformTransactionManager transactionManager,
                                           ReportAccessProperties reportAccessProperties) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
        this.reportTemplateService = reportTemplateService;
        this.reportMetricCatalogService = reportMetricCatalogService;
        this.dataSource = dataSource;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.reportAccessProperties = reportAccessProperties;
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        // One connection: a scope left on it would be read by the next run.
        // Flyway gets its own, since it needs a second one for its lock.
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "1");
        registry.add("spring.flyway.url", POSTGRES::getJdbcUrl);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    /**
     * Three courses loaded through the container superuser, which bypasses
     * RLS. By attempts, B (5) is above A (3) and C (1) below it, so ordering
     * by a metric in either direction would not give A, B, C. Course A also
     * gets an attempt of a student outside the read model and one of a
     * student of B that claims to be of A: neither may ever be counted.
     */
    @BeforeEach
    void setUp() throws Exception {
        // The connection tests prove nothing if someone widens the pool
        assertEquals(1, dataSource.unwrap(HikariDataSource.class).getMaximumPoolSize());
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        jdbcTemplate.update("DELETE FROM reporting.report_template");
        jdbcTemplate.update("DELETE FROM reporting.student_activity_summary");
        jdbcTemplate.update("DELETE FROM reporting.survey_summary");
        registerCourse(COURSE_A);
        registerCourse(COURSE_B);
        registerCourse(COURSE_C);
        insertStudent(COURSE_A, student("a1"), "GREEN");
        insertStudent(COURSE_A, student("a2"), "RED");
        insertStudent(COURSE_B, student("b1"), "GREEN");
        insertStudent(COURSE_B, student("b2"), "YELLOW");
        insertStudent(COURSE_C, student("c1"), "GREEN");
        insertAttempt("iso-a-1", COURSE_A, student("a1"), FIRST_WEEK);
        insertAttempt("iso-a-2", COURSE_A, student("a1"), SECOND_WEEK);
        insertAttempt("iso-a-3", COURSE_A, student("a2"), FIRST_WEEK);
        insertAttempt("iso-a-ghost", COURSE_A, "not-in-the-read-model", FIRST_WEEK);
        insertAttempt("iso-a-forged", COURSE_A, student("b1"), FIRST_WEEK);
        for (int i = 1; i <= 5; i++) {
            insertAttempt("iso-b-" + i, COURSE_B, student(i % 2 == 0 ? "b2" : "b1"), FIRST_WEEK);
        }
        insertAttempt("iso-c-1", COURSE_C, student("c1"), SECOND_WEEK);
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR,
                TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);
        t02ContractStatus = jdbcTemplate.queryForObject(
                "SELECT contract_status FROM reporting.source_contract WHERE source_team = 'T02'", String.class);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
        jdbcTemplate.update("UPDATE reporting.source_contract SET contract_status = ? WHERE source_team = 'T02'",
                t02ContractStatus);
    }

    @Test
    @DisplayName("A professor asking for the organization (no course_id) gets 403, even being a member of A")
    void run_professorWithoutCourse_returns403() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = runAs(PROFESSOR, "PROFESSOR", config(null, "COURSE"));

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value(DENIED))
                .andExpect(content().string(not(containsString(COURSE_B))));
    }

    @Test
    @DisplayName("An organization ADMIN without course reads every owned course in course order")
    void run_adminWithoutCourse_returnsEveryCourseOrderedByCourseNeverByMetric() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = runAs(ADMIN, "ADMIN", config(null, "COURSE"));

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN: by metric it would be B, A, C (descending) or C, A, B (ascending)
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(3))
                .andExpect(jsonPath("$.rows[0].dimensions.COURSE").value(COURSE_A))
                .andExpect(jsonPath("$.rows[0].values.WEEKLY_ACTIVITY").value(3))
                .andExpect(jsonPath("$.rows[1].dimensions.COURSE").value(COURSE_B))
                .andExpect(jsonPath("$.rows[1].values.WEEKLY_ACTIVITY").value(5))
                .andExpect(jsonPath("$.rows[2].dimensions.COURSE").value(COURSE_C))
                .andExpect(jsonPath("$.rows[2].values.WEEKLY_ACTIVITY").value(1));
    }

    @Test
    @DisplayName("ADMIN naming course B reads only B")
    void run_adminWithCourse_returnsOnlyThatCourse() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = runAs(ADMIN, "ADMIN", config(quoted(COURSE_B), "COURSE"));

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.rows[0].dimensions.COURSE").value(COURSE_B))
                .andExpect(jsonPath("$.rows[0].values.WEEKLY_ACTIVITY").value(5))
                .andExpect(content().string(not(containsString(COURSE_A))));
    }

    @ParameterizedTest(name = "{1} with course_id \"{0}\" gets 403")
    @CsvSource(delimiter = '|', value = {
        "ALL|ADMIN",
        "all|ADMIN",
        "' All '|ADMIN",
        "ALL|PROFESSOR",
        "all|PROFESSOR"
    })
    @DisplayName("The platform marker is never a course: course_id ALL in any case answers 403, also to ADMIN")
    void run_courseNamedLikeThePlatformMarker_returns403(String courseId, String role) throws Exception {
        // GIVEN
        when(teacherMembershipPort.isMember(courseId, PROFESSOR,
                TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);
        MockHttpServletRequestBuilder request = runAs("ADMIN".equals(role) ? ADMIN : PROFESSOR, role,
                config(quoted(courseId), "COURSE"));

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(DENIED))
                .andExpect(content().string(not(containsString(COURSE_A))));
    }

    @Test
    @DisplayName("A saved template is authorized again over HTTP: after losing course A the professor gets 403")
    void run_ownTemplateAfterLosingTheCourse_returns403() throws Exception {
        // GIVEN: saved while teaching A; then T02 stops confirming the membership
        authenticateAs(PROFESSOR, "PROFESSOR");
        long templateId = reportTemplateService.create(PROFESSOR, ReportTemplateDto.builder()
                .name("Weekly activity").courseId(COURSE_A)
                .config(ReportConfigDto.builder().courseId(COURSE_A)
                        .metrics(List.of(ReportMetric.WEEKLY_ACTIVITY))
                        .groupBy(List.of(ReportDimension.COURSE)).from(FROM).to(TO).build())
                .build()).getId();
        SecurityContextHolder.clearContext();
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR,
                TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(false);
        MockHttpServletRequestBuilder request = runAs(PROFESSOR, "PROFESSOR", "{\"template_id\": " + templateId + "}");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(DENIED));
    }

    @Test
    @DisplayName("An organization scope never outlives its run: the next RLS transaction sees nothing")
    void run_organizationRunThenScopelessTransaction_seesNoRowsOnTheSameConnection() throws Exception {
        // GIVEN: the ADMIN run applies the organization scope to the only connection
        mockMvc.perform(runAs(ADMIN, "ADMIN", config(null, "COURSE"))).andExpect(status().isOk());

        // WHEN: a new transaction on that connection takes the RLS role and sets no course
        Integer visibleRows = transactionTemplate.execute(transaction -> {
            jdbcTemplate.queryForObject("SELECT set_config('role', ?, true)", String.class,
                    reportAccessProperties.getRlsRole());
            return jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.student_activity_summary",
                    Integer.class);
        });
        String course = jdbcTemplate.queryForObject("SELECT current_setting('app.current_course', true)",
                String.class);
        String role = jdbcTemplate.queryForObject("SELECT current_user", String.class);

        // THEN: a leaked organization scope would let the five students through; without it RLS is fail-closed
        assertEquals(0, visibleRows, "The organization scope leaked to the next transaction");
        assertTrue(course == null || course.isEmpty(), () -> "The organization scope leaked: " + course);
        assertEquals(POSTGRES.getUsername(), role);
    }

    @Test
    @DisplayName("After a run the connection goes back clean: no course setting and not the RLS role")
    void run_afterItsTransaction_leavesNoScopeNorRoleOnTheConnection() throws Exception {
        // GIVEN
        mockMvc.perform(runAs(PROFESSOR, "PROFESSOR", config(quoted(COURSE_A), "COURSE")))
                .andExpect(status().isOk());

        // WHEN: the same and only connection, outside any transaction of the engine
        String course = jdbcTemplate.queryForObject("SELECT current_setting('app.current_course', true)",
                String.class);
        String role = jdbcTemplate.queryForObject("SELECT current_user", String.class);

        // THEN
        assertTrue(course == null || course.isEmpty(), () -> "The course scope leaked: " + course);
        assertEquals(POSTGRES.getUsername(), role);
    }

    @Test
    @DisplayName("Events without RLS are cut to the population of the scope: a ghost and a forged attempt never count")
    void run_professorOfTheCourse_ignoresAttemptsOutsideItsPopulation() throws Exception {
        // GIVEN: A has 3 attempts of its students, plus one ghost and one of a student of B claiming A
        MockHttpServletRequestBuilder request = runAs(PROFESSOR, "PROFESSOR",
                "{\"config\": {\"course_id\": \"" + COURSE_A + "\", "
                        + "\"metrics\": [\"WEEKLY_ACTIVITY\", \"ACTIVE_STUDENTS\"], \"group_by\": [\"COURSE\"], "
                        + period() + "}}");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.rows[0].values.WEEKLY_ACTIVITY").value(3))
                .andExpect(jsonPath("$.rows[0].values.ACTIVE_STUDENTS").value(2));
    }

    @ParameterizedTest(name = "group_by {0}")
    @CsvSource(delimiter = '|', value = {"COURSE\", \"WEEK", "COURSE\", \"RISK_LEVEL", "WEEK", "RISK_LEVEL"})
    @DisplayName("Whatever the grouping, a professor of A gets rows of A only and never another course")
    void run_professorGroupedByAnyDimension_getsOnlyItsCourse(String groupBy) throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = runAs(PROFESSOR, "PROFESSOR", config(quoted(COURSE_A), groupBy));

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN: the three attempts of A in total, nothing of B or C
        String body = result.andExpect(status().isOk())
                .andExpect(content().string(not(containsString(COURSE_B))))
                .andExpect(content().string(not(containsString(COURSE_C))))
                .andReturn().getResponse().getContentAsString();
        assertEquals(3, totalActivity(body), body);
        if (groupBy.startsWith("COURSE")) {
            result.andExpect(jsonPath("$.rows[*].dimensions.COURSE", everyItem(is(COURSE_A))));
        }
    }

    @Test
    @DisplayName("No student id leaves the engine: the organization report by every dimension carries none")
    void run_everyDimension_neverExposesStudentIds() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = runAs(ADMIN, "ADMIN",
                "{\"config\": {\"metrics\": [\"WEEKLY_ACTIVITY\", \"ACTIVE_STUDENTS\", \"APPROVAL_RATE\"], "
                        + "\"group_by\": [\"COURSE\", \"WEEK\", \"CHALLENGE\", \"RISK_LEVEL\"], " + period() + "}}");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isOk())
                .andExpect(content().string(not(containsString(STUDENT_PREFIX))))
                .andExpect(content().string(not(containsString("not-in-the-read-model"))));
    }

    @Test
    @DisplayName("A survey metric with the T02 contract agreed runs, and a survey below PAR-18 shows no value")
    void run_surveyMetricBelowTheMinimum_runsButHidesTheValue() throws Exception {
        // GIVEN: the catalog offers CSAT and a closed survey of A exists, but with a single answer
        jdbcTemplate.update("UPDATE reporting.source_contract SET contract_status = 'AGREED' WHERE source_team = 'T02'");
        jdbcTemplate.update("INSERT INTO reporting.survey_summary (organization_id, course_id, dimension, five_stars, survey_closed) "
                + "VALUES ('11111111-1111-4111-8111-111111111111', ?, 'COURSE', 1, true)", COURSE_A);
        assertEquals(MetricAvailability.AVAILABLE, availabilityOf(ReportMetric.CSAT_SATISFIED_PCT));
        MockHttpServletRequestBuilder request = runAs(ADMIN, "ADMIN",
                "{\"config\": {\"course_id\": \"" + COURSE_A + "\", "
                        + "\"metrics\": [\"CSAT_SATISFIED_PCT\", \"ACTIVE_STUDENTS\"], \"group_by\": [\"COURSE\"], "
                        + period() + "}}");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN: one answer would be 100 % satisfied; PAR-18 keeps the value hidden, in the row of the course
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.metrics.length()").value(2))
                .andExpect(jsonPath("$.unavailable_metrics.length()").value(0))
                .andExpect(jsonPath("$.rows[0].values.CSAT_SATISFIED_PCT").doesNotExist())
                .andExpect(jsonPath("$.rows[0].values.ACTIVE_STUDENTS").value(2));
    }
    private MetricAvailability availabilityOf(ReportMetric metric) {
        return reportMetricCatalogService.listMetrics().stream()
                .filter(info -> info.getMetric() == metric)
                .map(ReportMetricInfoDto::getAvailability)
                .findFirst().orElseThrow();
    }

    private static String config(String courseJson, String groupBy) {
        String course = courseJson == null ? "" : "\"course_id\": " + courseJson + ", ";
        return "{\"config\": {" + course + "\"metrics\": [\"WEEKLY_ACTIVITY\"], \"group_by\": [\"" + groupBy + "\"], "
                + period() + "}, \"page\": 0, \"size\": 100}";
    }

    private static String period() {
        return "\"from\": \"" + FROM + "\", \"to\": \"" + TO + "\"";
    }

    private static String quoted(String value) {
        return "\"" + value + "\"";
    }

    private static String student(String suffix) {
        return STUDENT_PREFIX + suffix;
    }

    // Sum of WEEKLY_ACTIVITY over the rows, read from the JSON body.
    private static long totalActivity(String body) {
        List<Number> values = JsonPath.read(body, "$.rows[*].values.WEEKLY_ACTIVITY");
        return values.stream().mapToLong(Number::longValue).sum();
    }

    private static MockHttpServletRequestBuilder runAs(String userId, String roles, String body) {
        return post(RUN_PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", userId)
                .header("X-User-Roles", roles)
                .header(OrganizationContext.ORGANIZATION_HEADER,
                        TestOrganizations.ORGANIZATION_ID.toString());
    }

    private static void authenticateAs(String userId, String role) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                userId, null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-User-Id", userId);
        request.addHeader("X-User-Roles", role);
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER,
                TestOrganizations.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private void registerCourse(String courseId) {
        jdbcTemplate.update("INSERT INTO reporting.course_organization (course_id, organization_id) "
                        + "VALUES (?, ?) ON CONFLICT (course_id) DO NOTHING",
                courseId, TestOrganizations.ORGANIZATION_ID);
    }

    private void insertStudent(String courseId, String studentId, String riskLevel) {
        jdbcTemplate.update("INSERT INTO reporting.student_activity_summary "
                        + "(organization_id, course_id, student_id, attempts, passed, failed, risk_level) VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, 0, 0, 0, ?)",
                courseId, studentId, riskLevel);
    }

    // ingested_event is append-only (a trigger rejects DELETE): the events are
    // loaded once per container and every later load is a no-op.
    private void insertAttempt(String eventId, String courseId, String studentId, String occurredAt) {
        String payload = ("{\"id_course\": \"%s\", \"id_user\": \"%s\", \"challenge_id\": \"ch-1\", "
                + "\"result\": {\"status\": \"APPROVED\"}}").formatted(courseId, studentId);
        jdbcTemplate.update("INSERT INTO reporting.ingested_event "
                        + "(organization_id, event_id, source_team, topic, event_type, producer, occurred_at, payload) "
                        + "VALUES (?, ?, 'T03', 'challenges.events', 'CHALLENGE_COMPLETED', 'challenges-service', "
                        + "?::timestamptz, ?::jsonb) ON CONFLICT (organization_id, topic, event_id) DO NOTHING",
                TestOrganizations.ORGANIZATION_ID, eventId, occurredAt, payload);
    }
}
