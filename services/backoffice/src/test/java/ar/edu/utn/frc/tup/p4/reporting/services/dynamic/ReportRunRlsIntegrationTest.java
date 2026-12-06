package ar.edu.utn.frc.tup.p4.reporting.services.dynamic;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportTemplateDto;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportTemplateService;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ActivityQueryStrategy;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPeriodResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPlan;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Dynamic report engine (US-15) on a real PostgreSQL with the row level
 * security of V20: the real chain ReportRunService, ScopedReportRunner,
 * ReportScopeResolver, TenantContext and repositories, with the catalog and
 * the saved templates (V21) behind their adapters. Only the T02 membership
 * is a mock. The explicit course filter of the engine would pass most cases
 * without RLS; the policies themselves are proven by the two tests that ask
 * the strategy for more than the scope applied to the transaction.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("Dynamic report run on PostgreSQL with row level security (US-15)")
class ReportRunRlsIntegrationTest {

    private static final String RUN_PATH = "/api/backoffice/reports/run";
    private static final String COURSE_A = "CURS-A";
    private static final String COURSE_B = "CURS-B";
    private static final String PROFESSOR = "b64b8c0b-0ada-53ca-a8cf-066b388eb403";
    private static final String ADMIN = "c0c5941e-b886-5f54-944d-cad965f6909f";
    private static final UUID ORGANIZATION_A = TestOrganizations.ORGANIZATION_ID;
    private static final UUID ORGANIZATION_B = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final LocalDate FROM = LocalDate.of(2026, 9, 1);
    private static final LocalDate TO = LocalDate.of(2026, 9, 30);
    private static final String INSIDE_PERIOD = "2026-09-10T15:00:00Z";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Courses service membership: false (fail-closed) unless a test says otherwise. */
    @MockitoBean
    private TeacherMembershipPort teacherMembershipPort;

    /** The real tenant context, watched to count how often a run applies its scope. */
    @MockitoSpyBean
    private TenantContext tenantContext;

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;
    private final ReportRunService reportRunService;
    private final ReportTemplateService reportTemplateService;
    private final ReportScopeResolver reportScopeResolver;
    private final ActivityQueryStrategy activityQueryStrategy;
    private final ReportPeriodResolver reportPeriodResolver;
    private final TransactionTemplate readOnlyTransaction;

    private MockMvc mockMvc;

    ReportRunRlsIntegrationTest(WebApplicationContext webApplicationContext, JdbcTemplate jdbcTemplate,
                                ReportRunService reportRunService, ReportTemplateService reportTemplateService,
                                ReportScopeResolver reportScopeResolver,
                                ActivityQueryStrategy activityQueryStrategy,
                                ReportPeriodResolver reportPeriodResolver,
                                PlatformTransactionManager transactionManager) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
        this.reportRunService = reportRunService;
        this.reportTemplateService = reportTemplateService;
        this.reportScopeResolver = reportScopeResolver;
        this.activityQueryStrategy = activityQueryStrategy;
        this.reportPeriodResolver = reportPeriodResolver;
        this.readOnlyTransaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction.setReadOnly(true);
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
    }

    /**
     * Loads two courses through the container superuser, which bypasses RLS:
     * course A has 3 attempts of its two students, course B has 2 of its one.
     * The attempt of a student outside the read model must never be counted.
     */
    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        setOrganizationContext(ORGANIZATION_A);
        jdbcTemplate.update("DELETE FROM reporting.report_template");
        jdbcTemplate.update("DELETE FROM reporting.student_activity_summary");
        jdbcTemplate.update("DELETE FROM reporting.survey_nps_summary");
        jdbcTemplate.update("DELETE FROM reporting.survey_summary");
        jdbcTemplate.update("DELETE FROM reporting.course_organization");
        jdbcTemplate.update("INSERT INTO reporting.course_organization (course_id, organization_id) VALUES (?, ?), (?, ?)",
                COURSE_A, ORGANIZATION_A, COURSE_B, ORGANIZATION_B);
        insertStudent(COURSE_A, "a-1", "GREEN", ORGANIZATION_A);
        insertStudent(COURSE_A, "a-2", "RED", ORGANIZATION_A);
        insertStudent(COURSE_B, "b-1", "GREEN", ORGANIZATION_B);
        insertAttempt("evt-a-1", COURSE_A, "a-1", ORGANIZATION_A);
        insertAttempt("evt-a-2", COURSE_A, "a-1", ORGANIZATION_A);
        insertAttempt("evt-a-3", COURSE_A, "a-2", ORGANIZATION_A);
        insertAttempt("evt-a-ghost", COURSE_A, "not-in-the-read-model", ORGANIZATION_A);
        insertAttempt("evt-b-1", COURSE_B, "b-1", ORGANIZATION_B);
        insertAttempt("evt-b-2", COURSE_B, "b-1", ORGANIZATION_B);
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR, ORGANIZATION_A.toString())).thenReturn(true);
        clearInvocations(tenantContext);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("A professor of course A gets only the row of A, with its own attempts (A to A)")
    void run_professorOfTheCourse_returnsOnlyItsCourseRow() {
        // GIVEN
        authenticateAs(PROFESSOR, "PROFESSOR");

        // WHEN
        ReportRunResponseDto response = reportRunService.run(inline(weeklyActivityByCourse(COURSE_A)));

        // THEN
        assertEquals(List.of(ReportMetric.WEEKLY_ACTIVITY), response.getMetrics());
        assertEquals(List.of(), response.getUnavailableMetrics());
        assertEquals(1, response.getTotalElements());
        assertEquals(List.of(COURSE_A), coursesOf(response));
        assertActivity(3, response.getRows().get(0));
    }

    @Test
    @DisplayName("One run applies its scope to the transaction exactly once")
    void run_professorOfTheCourse_appliesTheScopeOnce() {
        // GIVEN
        authenticateAs(PROFESSOR, "PROFESSOR");

        // WHEN
        reportRunService.run(inline(weeklyActivityByCourse(COURSE_A)));

        // THEN
        verify(tenantContext, times(1)).apply(any());
        verify(tenantContext).apply(ReportScope.forCourse(COURSE_A, ORGANIZATION_A));
    }

    @Test
    @DisplayName("A professor of course A asking for course B is denied and nothing is applied (A to B)")
    void run_professorOfAnotherCourse_isDenied() {
        // GIVEN: member of A only; the mock answers false for B
        authenticateAs(PROFESSOR, "PROFESSOR");
        ReportRunRequestDto request = inline(weeklyActivityByCourse(COURSE_B));

        // WHEN / THEN
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> reportRunService.run(request));
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("A professor never runs the platform report, even being a member of a course")
    void run_professorWithoutCourse_isDenied() {
        // GIVEN
        authenticateAs(PROFESSOR, "PROFESSOR");
        ReportRunRequestDto request = inline(weeklyActivityByCourse(null));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> reportRunService.run(request));
    }

    @Test
    @DisplayName("An organization ADMIN without a course reads only that organization's rows")
    void run_organizationAdminWithoutCourse_returnsItsCourses() {
        // GIVEN
        authenticateAs(ADMIN, "ADMIN");

        // WHEN
        ReportRunResponseDto response = reportRunService.run(inline(weeklyActivityByCourse(null)));

        // THEN
        assertEquals(List.of(COURSE_A), coursesOf(response));
        assertActivity(3, response.getRows().get(0));
        verify(tenantContext, times(1)).apply(ReportScope.forOrganization(ORGANIZATION_A));
    }

    @Test
    @DisplayName("A platform ADMIN without organization context cannot read organizational reports")
    void run_platformAdminWithoutOrganization_returnsNotFound() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        authenticateAs(ADMIN, "ADMIN");

        // WHEN
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> reportRunService.run(inline(weeklyActivityByCourse(null))));

        // THEN
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("The risk distribution is read from the read model under the scope of the course")
    void run_riskDistributionOfTheCourse_countsOnlyItsStudents() {
        // GIVEN
        authenticateAs(PROFESSOR, "PROFESSOR");
        ReportConfigDto config = ReportConfigDto.builder().courseId(COURSE_A)
                .metrics(List.of(ReportMetric.RISK_DISTRIBUTION))
                .groupBy(List.of(ReportDimension.RISK_LEVEL)).build();

        // WHEN
        ReportRunResponseDto response = reportRunService.run(inline(config));

        // THEN: one GREEN and one RED in A; the GREEN student of B is not counted
        long students = response.getRows().stream()
                .map(row -> row.getValues().get(ReportMetric.RISK_DISTRIBUTION))
                .filter(value -> value != null)
                .mapToLong(BigDecimal::longValueExact).sum();
        assertEquals(2, students);
    }

    @Test
    @DisplayName("An organization ADMIN reads the closed surveys of its own courses, never those of another organization")
    void run_surveyMetricsAsOrganizationAdmin_returnsOnlyItsOwnSurveys() {
        // GIVEN: both courses have a closed survey with enough people; B belongs to another organization
        insertSurvey(COURSE_A, ORGANIZATION_A, new int[] {0, 1, 1, 3, 3}, 2, 10, true);
        insertSurvey(COURSE_B, ORGANIZATION_B, new int[] {0, 0, 0, 0, 9}, 0, 9, true);
        authenticateAs(ADMIN, "ADMIN");

        // WHEN
        ReportRunResponseDto response = reportRunService.run(inline(surveyByCourse(null,
                ReportMetric.CSAT_SATISFIED_PCT, ReportMetric.CSAT_DETRACTOR_PCT, ReportMetric.SURVEY_RESPONSES,
                ReportMetric.SURVEY_ABSTENTIONS)));

        // THEN: 7 of 8 answers are 4 or 5 stars; the platform view of A never mentions B
        assertEquals(List.of(), response.getUnavailableMetrics());
        assertEquals(List.of(COURSE_A), coursesOf(response));
        ReportRowDto row = response.getRows().get(0);
        assertEquals(0, new BigDecimal("75.0").compareTo(row.getValues().get(ReportMetric.CSAT_SATISFIED_PCT)));
        assertEquals(0, new BigDecimal("12.5").compareTo(row.getValues().get(ReportMetric.CSAT_DETRACTOR_PCT)));
        assertEquals(0, BigDecimal.valueOf(8).compareTo(row.getValues().get(ReportMetric.SURVEY_RESPONSES)));
        assertEquals(0, BigDecimal.valueOf(2).compareTo(row.getValues().get(ReportMetric.SURVEY_ABSTENTIONS)));
    }

    @Test
    @DisplayName("A survey with fewer people than PAR-18 shows no value, not even a count")
    void run_surveyBelowTheMinimumOrOpen_returnsEmptyCells() {
        // GIVEN: 3 people answered in A, and PAR-18 is 5 in the seed
        insertSurvey(COURSE_A, ORGANIZATION_A, new int[] {0, 0, 0, 1, 2}, 0, 3, true);
        authenticateAs(ADMIN, "ADMIN");

        // WHEN
        ReportRunResponseDto response = reportRunService.run(inline(surveyByCourse(null,
                ReportMetric.CSAT_SATISFIED_PCT, ReportMetric.SURVEY_RESPONSES)));

        // THEN
        assertEquals(List.of(COURSE_A), coursesOf(response));
        assertNull(response.getRows().get(0).getValues().get(ReportMetric.CSAT_SATISFIED_PCT));
        assertNull(response.getRows().get(0).getValues().get(ReportMetric.SURVEY_RESPONSES));
    }

    @Test
    @DisplayName("Activity and survey metrics of one report come out in the same row of the course")
    void run_activityAndSurveyMetrics_shareTheRowOfTheCourse() {
        // GIVEN
        insertSurvey(COURSE_A, ORGANIZATION_A, new int[] {0, 0, 0, 0, 6}, 0, 6, true);
        authenticateAs(ADMIN, "ADMIN");

        // WHEN
        ReportRunResponseDto response = reportRunService.run(inline(surveyByCourse(null,
                ReportMetric.WEEKLY_ACTIVITY, ReportMetric.CSAT_SATISFIED_PCT)));

        // THEN
        assertEquals(List.of(COURSE_A), coursesOf(response));
        ReportRowDto row = response.getRows().get(0);
        assertActivity(3, row);
        assertEquals(0, new BigDecimal("100.0").compareTo(row.getValues().get(ReportMetric.CSAT_SATISFIED_PCT)));
    }

    @Test
    @DisplayName("A professor of the course reads the survey of that course only")
    void run_surveyMetricsAsProfessor_returnsTheSurveyOfItsCourse() {
        // GIVEN
        insertSurvey(COURSE_A, ORGANIZATION_A, new int[] {0, 0, 1, 2, 3}, 0, 6, true);
        insertSurvey(COURSE_B, ORGANIZATION_B, new int[] {0, 0, 0, 0, 9}, 0, 9, true);
        authenticateAs(PROFESSOR, "PROFESSOR");

        // WHEN
        ReportRunResponseDto response = reportRunService.run(inline(surveyByCourse(COURSE_A,
                ReportMetric.SURVEY_RESPONSES)));

        // THEN
        assertEquals(List.of(COURSE_A), coursesOf(response));
        assertEquals(0, BigDecimal.valueOf(6).compareTo(response.getRows().get(0).getValues()
                .get(ReportMetric.SURVEY_RESPONSES)));
    }

    @Test
    @DisplayName("Inside a course A scope the database hides course B even if the strategy is asked for it")
    void execute_scopeOfAnotherCourseThanTheApplied_databaseHidesItsRows() {
        // GIVEN: the transaction is scoped to A, but the strategy is asked for B and for the platform
        authenticateAs(PROFESSOR, "PROFESSOR");
        ReportPlan plan = planByCourse();

        // WHEN
        List<List<ReportRowDto>> rows = readOnlyTransaction.execute(status -> {
            reportScopeResolver.resolve(COURSE_A);
            return List.of(
                    activityQueryStrategy.execute(plan, ReportScope.ofCourse(COURSE_B)),
                    activityQueryStrategy.execute(plan, ReportScope.all()));
        });

        // THEN: nothing of B, and the platform read shrinks to A
        assertEquals(List.of(), rows.get(0));
        assertEquals(1, rows.get(1).size());
        assertEquals(COURSE_A, rows.get(1).get(0).getDimensions().get(ReportDimension.COURSE));
        assertActivity(3, rows.get(1).get(0));
    }

    @Test
    @DisplayName("The strategy called without the transaction of a resolved scope is rejected")
    void execute_withoutTransaction_isRejected() {
        // GIVEN
        ReportPlan plan = planByCourse();
        ReportScope scope = ReportScope.ofCourse(COURSE_A);

        // WHEN / THEN
        assertThrows(IllegalTransactionStateException.class, () -> activityQueryStrategy.execute(plan, scope));
    }

    @Test
    @DisplayName("A saved template runs by id, end to end over the table of V21")
    void run_ownTemplate_runsItsSavedDefinition() {
        // GIVEN
        authenticateAs(PROFESSOR, "PROFESSOR");
        long templateId = saveTemplate(PROFESSOR, COURSE_A);
        clearInvocations(tenantContext);

        // WHEN
        ReportRunResponseDto response = reportRunService.run(ReportRunRequestDto.builder()
                .templateId(templateId).build());

        // THEN
        assertEquals(List.of(COURSE_A), coursesOf(response));
        assertActivity(3, response.getRows().get(0));
        verify(tenantContext, times(1)).apply(ReportScope.forCourse(COURSE_A, ORGANIZATION_A));
    }

    @Test
    @DisplayName("The template of someone else answers 404 like a missing one, even to an ADMIN")
    void run_templateOfAnotherOwner_isNotFoundLikeAMissingOne() {
        // GIVEN
        authenticateAs(PROFESSOR, "PROFESSOR");
        long foreignId = saveTemplate(PROFESSOR, COURSE_A);
        long missingId = foreignId + 1_000;
        clearInvocations(tenantContext);
        authenticateAs(ADMIN, "ADMIN");

        // WHEN
        ResourceNotFoundException foreign = assertThrows(ResourceNotFoundException.class,
                () -> reportRunService.run(ReportRunRequestDto.builder().templateId(foreignId).build()));
        ResourceNotFoundException missing = assertThrows(ResourceNotFoundException.class,
                () -> reportRunService.run(ReportRunRequestDto.builder().templateId(missingId).build()));

        // THEN
        assertEquals(HttpStatus.NOT_FOUND, foreign.getStatusCode());
        assertEquals(missing.getStatusCode(), foreign.getStatusCode());
        assertEquals("Report template %d was not found".formatted(foreignId), foreign.getReason());
        assertEquals("Report template %d was not found".formatted(missingId), missing.getReason());
        // Only the lookup applies the organization scope the policy of report_template needs;
        // no course scope is applied because the run stops before the report is resolved.
        verify(tenantContext, never()).apply(argThat(scope -> !scope.isAllCourses()));
    }

    @Test
    @DisplayName("The course of a template is authorized again when it runs: a lost membership is 403")
    void run_ownTemplateAfterLosingTheCourse_isDenied() {
        // GIVEN: saved while teaching A; then T02 stops confirming the membership
        authenticateAs(PROFESSOR, "PROFESSOR");
        long templateId = saveTemplate(PROFESSOR, COURSE_A);
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR, ORGANIZATION_A.toString())).thenReturn(false);
        ReportRunRequestDto request = ReportRunRequestDto.builder().templateId(templateId).build();

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> reportRunService.run(request));
    }

    @Test
    @DisplayName("Over HTTP: the member gets its course and a foreign organization's course gets 404")
    void postRun_professor_returnsItsCourseAndIsDeniedTheOther() throws Exception {
        // GIVEN: member of A only

        // WHEN
        ResultActions own = mockMvc.perform(runAs(PROFESSOR, "PROFESSOR", COURSE_A));
        ResultActions foreign = mockMvc.perform(runAs(PROFESSOR, "PROFESSOR", COURSE_B));

        // THEN
        own.andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.rows[0].dimensions.COURSE").value(COURSE_A))
                .andExpect(jsonPath("$.rows[0].values.WEEKLY_ACTIVITY").value(3))
                .andExpect(jsonPath("$.unavailable_metrics.length()").value(0))
                .andExpect(jsonPath("$.freshness.sources[0].source_team").value("T03"))
                .andExpect(content().string(not(containsString(COURSE_B))));
        foreign.andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    private static ReportConfigDto weeklyActivityByCourse(String courseId) {
        return ReportConfigDto.builder().courseId(courseId)
                .metrics(List.of(ReportMetric.WEEKLY_ACTIVITY))
                .groupBy(List.of(ReportDimension.COURSE))
                .from(FROM).to(TO).build();
    }

    private static ReportRunRequestDto inline(ReportConfigDto config) {
        return ReportRunRequestDto.builder().config(config).build();
    }

    private ReportPlan planByCourse() {
        return new ReportPlan(List.of(ReportMetric.WEEKLY_ACTIVITY), List.of(ReportDimension.COURSE), List.of(),
                reportPeriodResolver.resolve(FROM, TO));
    }

    private long saveTemplate(String ownerId, String courseId) {
        ReportTemplateDto saved = reportTemplateService.create(ownerId, ReportTemplateDto.builder()
                .name("Weekly activity").courseId(courseId).config(weeklyActivityByCourse(courseId)).build());
        return saved.getId();
    }

    private static List<String> coursesOf(ReportRunResponseDto response) {
        return response.getRows().stream().map(row -> row.getDimensions().get(ReportDimension.COURSE)).toList();
    }

    private static void assertActivity(int expected, ReportRowDto row) {
        BigDecimal value = row.getValues().get(ReportMetric.WEEKLY_ACTIVITY);
        assertTrue(value != null && BigDecimal.valueOf(expected).compareTo(value) == 0,
                () -> "Expected " + expected + " attempts but was " + value);
    }

    private static MockHttpServletRequestBuilder runAs(String userId, String roles, String courseId) {
        String body = "{\"config\": {\"course_id\": \"" + courseId + "\", \"metrics\": [\"WEEKLY_ACTIVITY\"], "
                + "\"group_by\": [\"COURSE\"], \"from\": \"" + FROM + "\", \"to\": \"" + TO + "\"}, "
                + "\"page\": 0, \"size\": 50}";
        return post(RUN_PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", userId)
                .header("X-User-Roles", roles)
                .header(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_A.toString());
    }

    /** Authenticates the caller and sets the identity headers the permission evaluator reads. */
    private static void authenticateAs(String userId, String role) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                userId, null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        MockHttpServletRequest request = currentRequest();
        request.removeHeader("X-Principal-Type");
        request.removeHeader("X-User-Id");
        request.removeHeader("X-User-Roles");
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-User-Id", userId);
        request.addHeader("X-User-Roles", role);
    }

    /** Sets the organization of the request, keeping the identity headers of the current caller. */
    private static void setOrganizationContext(UUID organizationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes previous
                && previous.getRequest() instanceof MockHttpServletRequest previousRequest) {
            for (String name : List.of("X-Principal-Type", "X-User-Id", "X-User-Roles")) {
                if (previousRequest.getHeader(name) != null) {
                    request.addHeader(name, previousRequest.getHeader(name));
                }
            }
        }
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, organizationId.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static MockHttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                && attributes.getRequest() instanceof MockHttpServletRequest request) {
            return request;
        }
        MockHttpServletRequest request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        return request;
    }

    private static ReportConfigDto surveyByCourse(String courseId, ReportMetric... metrics) {
        return ReportConfigDto.builder().courseId(courseId).metrics(List.of(metrics))
                .groupBy(List.of(ReportDimension.COURSE)).from(FROM).to(TO).build();
    }

    /** One closed or open survey summary of a course, loaded through the superuser, which bypasses RLS. */
    private void insertSurvey(String courseId, UUID organizationId, int[] stars, int abstentions, int submissions,
                              boolean closed) {
        jdbcTemplate.update("INSERT INTO reporting.survey_summary (course_id, dimension, organization_id, one_star, "
                        + "two_stars, three_stars, four_stars, five_stars, abstentions, survey_closed, "
                        + "eligible_students, submissions) VALUES (?, 'COURSE', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                courseId, organizationId, stars[0], stars[1], stars[2], stars[3], stars[4], abstentions, closed,
                submissions + 2, submissions);
    }

    private void insertStudent(String courseId, String studentId, String riskLevel, UUID organizationId) {
        jdbcTemplate.update("INSERT INTO reporting.student_activity_summary "
                        + "(course_id, student_id, organization_id, attempts, passed, failed, risk_level) "
                        + "VALUES (?, ?, ?, 0, 0, 0, ?)", courseId, studentId, organizationId, riskLevel);
    }

    // ingested_event is append-only (a trigger rejects DELETE), so the events
    // are loaded once and every later attempt to load them again is a no-op.
    private void insertAttempt(String eventId, String courseId, String studentId, UUID organizationId) {
        String payload = "{\"id_course\": \"%s\", \"id_user\": \"%s\", \"result\": {\"status\": \"APPROVED\"}}"
                .formatted(courseId, studentId);
        jdbcTemplate.update("INSERT INTO reporting.ingested_event "
                        + "(event_id, organization_id, source_team, topic, event_type, producer, occurred_at, payload) "
                        + "VALUES (?, ?, 'T03', 'challenges.events', 'CHALLENGE_COMPLETED', 'challenges-service', "
                        + "?::timestamptz, ?::jsonb) ON CONFLICT (organization_id, topic, event_id) DO NOTHING",
                eventId, organizationId, INSIDE_PERIOD, payload);
    }
}
