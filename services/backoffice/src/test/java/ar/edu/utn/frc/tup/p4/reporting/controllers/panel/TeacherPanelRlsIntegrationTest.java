package ar.edu.utn.frc.tup.p4.reporting.controllers.panel;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentActivitySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentActivitySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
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

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU12 integration suite on a real PostgreSQL (#314). The HTTP tests check the
 * access rules end to end (Gateway filter, panel, real ReportScopeResolver and
 * tenant context, real read model); they pass even without RLS, because the
 * query already filters by course. The V20 policies themselves are proven by
 * resolve_professorScopedToCourse_databaseHidesOtherCourses, which asks for
 * another course inside a course scope through Hibernate.
 * See also TeacherPanelAccessIntegrationTest (H2, mocked read model) and
 * ReportingRlsIntegrationTest (the policies alone over JDBC).
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("Teacher panel on PostgreSQL with row level security (HU12 #314)")
class TeacherPanelRlsIntegrationTest {

    private static final String PANEL_PATH = "/api/backoffice/reports/courses/{courseId}/teacher";
    private static final String PLATFORM_PANEL_PATH = "/api/backoffice/reports/platform/teacher";
    private static final String COURSE_A = "CURS-A";
    private static final String COURSE_B = "CURS-B";
    private static final String UNKNOWN_COURSE = "CURS-Z";
    private static final String COURSE_NEW = "CURS-NEW";
    private static final String PROFESSOR = "b64b8c0b-0ada-53ca-a8cf-066b388eb403";
    private static final String ADMIN = "c0c5941e-b886-5f54-944d-cad965f6909f";
    private static final String DENIED_MESSAGE = "The report is not available for this course";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Courses service membership: false (fail-closed) unless a test says otherwise. */
    @MockitoBean
    private TeacherMembershipPort teacherMembershipPort;

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;
    private final ReportScopeResolver reportScopeResolver;
    private final StudentActivitySummaryRepository studentActivitySummaryRepository;
    private final TransactionTemplate readOnlyTransaction;

    private MockMvc mockMvc;

    TeacherPanelRlsIntegrationTest(WebApplicationContext webApplicationContext, JdbcTemplate jdbcTemplate,
                                   ReportScopeResolver reportScopeResolver,
                                   StudentActivitySummaryRepository studentActivitySummaryRepository,
                                   PlatformTransactionManager transactionManager) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
        this.reportScopeResolver = reportScopeResolver;
        this.studentActivitySummaryRepository = studentActivitySummaryRepository;
        this.readOnlyTransaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction.setReadOnly(true);
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
    }

    /**
     * Loads two courses through the container superuser, which bypasses RLS:
     * course A approves 10 of 20 attempts (50%), course B 10 of 10 (100%), so a
     * rate mixing both courses (66.67%) would show in the panel of A.
     */
    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        jdbcTemplate.update("DELETE FROM reporting.student_lives_balance");
        jdbcTemplate.update("DELETE FROM reporting.student_activity_summary");
        jdbcTemplate.update("DELETE FROM reporting.cohort_roster");
        jdbcTemplate.update("DELETE FROM reporting.course_organization");
        registerCourse(COURSE_A);
        registerCourse(COURSE_B);
        insertStudent(COURSE_A, "a-green", 8, 2, "GREEN");
        insertStudent(COURSE_A, "a-red", 2, 8, "RED");
        insertStudent(COURSE_B, "b-green", 10, 0, "GREEN");
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("A professor of course A reads only the students of course A (A to A, 200)")
    void getTeacherPanel_professorOfTheCourse_returnsOnlyItsStudents() throws Exception {
        // GIVEN
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR, TestOrganizations.ORGANIZATION_ID.toString()))
                .thenReturn(true);

        // WHEN
        ResultActions result = mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", COURSE_A));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(COURSE_A))
                .andExpect(jsonPath("$.students.length()").value(2))
                .andExpect(jsonPath("$.students[*].student_id", containsInAnyOrder("a-green", "a-red")));
    }

    @Test
    @DisplayName("The aggregates of course A use only course A: no cross-course comparison (CA4)")
    void getTeacherPanel_professorOfTheCourse_aggregatesOnlyItsCourse() throws Exception {
        // GIVEN
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR, TestOrganizations.ORGANIZATION_ID.toString()))
                .thenReturn(true);

        // WHEN
        ResultActions result = mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", COURSE_A));

        // THEN: 50% is course A alone; mixing in course B would give 66.67%
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.course_approval_rate").value(50.0))
                .andExpect(jsonPath("$.risk_distribution.GREEN").value(1))
                .andExpect(jsonPath("$.risk_distribution.YELLOW").value(0))
                .andExpect(jsonPath("$.risk_distribution.RED").value(1));
    }

    @Test
    @DisplayName("The panel carries the global PAR-12 of the cohort, read outside the RLS transaction (HU24)")
    void getTeacherPanel_professorOfTheCourse_carriesGlobalLivesConfig() throws Exception {
        // GIVEN: T02 cohort configuration off (default), PAR-12 as seeded by the migrations
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR,
                TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);
        Integer initialLives = jdbcTemplate.queryForObject("SELECT (value->>'initial_lives')::int"
                + " FROM administration.global_parameter WHERE param_key = 'PAR-12'", Integer.class);
        Integer maxLives = jdbcTemplate.queryForObject("SELECT (value->>'max_lives')::int"
                + " FROM administration.global_parameter WHERE param_key = 'PAR-12'", Integer.class);

        // WHEN
        ResultActions result = mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", COURSE_A));

        // THEN: backoffice_rls only reads global_parameter_history; GLOBAL proves it was not used
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.lives_config.initial_lives").value(initialLives))
                .andExpect(jsonPath("$.lives_config.max_lives").value(maxLives))
                .andExpect(jsonPath("$.lives_config.source").value("GLOBAL"));
    }

    @Test
    @DisplayName("Each student carries its current lives (V51), read by the RLS role; no row means null lives")
    void getTeacherPanel_professorOfTheCourse_carriesTheLivesOfItsStudents() throws Exception {
        // GIVEN: a seed in A, nothing for a-red, and lives in B that must not leak
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR, TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);
        jdbcTemplate.update("INSERT INTO reporting.student_lives_balance "
                + "(course_id, student_id, current_lives, source, as_of, last_event_id) VALUES "
                + "(?, 'a-green', 5, 'SEED', now(), NULL), (?, 'b-green', 2, 'EVENT', now(), 'e-b')",
                COURSE_A, COURSE_B);

        // WHEN
        ResultActions result = mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", COURSE_A));

        // THEN: 5 is above the 3 hearts of PAR-12 and is kept; the seed is off, so a-red stays null
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.students.length()").value(2))
                .andExpect(jsonPath("$.students[?(@.student_id == 'a-green')].current_lives").value(5))
                .andExpect(jsonPath("$.students[?(@.student_id == 'a-red')].current_lives").value(contains(nullValue())))
                .andExpect(jsonPath("$.students[?(@.student_id == 'a-red')].lives_exhausted").value(0));
    }

    @Test
    @DisplayName("A professor of course A asking for course B gets 403 without its data (A to B)")
    void getTeacherPanel_professorOfAnotherCourse_returns403WithoutItsData() throws Exception {
        // GIVEN: member of A only; the mock answers false for B
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR, TestOrganizations.ORGANIZATION_ID.toString()))
                .thenReturn(true);

        // WHEN
        ResultActions result = mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", COURSE_B));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(content().string(not(containsString("b-green"))));
    }

    @Test
    @DisplayName("A professor without any membership gets 403 (fail-closed)")
    void getTeacherPanel_professorWithoutMembership_returns403() throws Exception {
        // GIVEN: no membership stubbed, the port answers false

        // WHEN
        ResultActions result = mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", COURSE_A));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @DisplayName("A professor T02 confirms reads a course no Courses event announced, and it gets registered")
    void getTeacherPanel_professorOfUnregisteredCourse_registersTheCourseAndReturns200() throws Exception {
        // GIVEN: rows for the course but no ownership row, as for a cohort that never emitted an event
        insertStudent(COURSE_NEW, "n-green", 5, 0, "GREEN");
        when(teacherMembershipPort.isMember(COURSE_NEW, PROFESSOR, TestOrganizations.ORGANIZATION_ID.toString()))
                .thenReturn(true);

        // WHEN: the first request registers it (inside the read-only transaction of the panel), the second finds it
        ResultActions first = mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", COURSE_NEW));
        ResultActions second = mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", COURSE_NEW));

        // THEN
        first.andExpect(status().isOk())
                .andExpect(jsonPath("$.students[0].student_id").value("n-green"));
        second.andExpect(status().isOk());
        assertEquals(TestOrganizations.ORGANIZATION_ID.toString(), ownerOf(COURSE_NEW));
    }

    @Test
    @DisplayName("A professor T02 does not confirm gets 404 for an unregistered course, and nothing is registered")
    void getTeacherPanel_professorNotConfirmedByT02_leavesTheCourseUnregistered() throws Exception {
        // GIVEN: the port answers false, as when the membership is off or the user does not teach there
        insertStudent(COURSE_NEW, "n-green", 5, 0, "GREEN");

        // WHEN
        ResultActions result = mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", COURSE_NEW));

        // THEN
        result.andExpect(status().isNotFound());
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM reporting.course_organization WHERE course_id = ?", Integer.class, COURSE_NEW));
    }

    @Test
    @DisplayName("A course another organization already owns stays a 404 and keeps its first owner")
    void getTeacherPanel_courseOwnedByAnotherOrganization_keepsItsOwner() throws Exception {
        // GIVEN: the course belongs to the other organization, and the port would confirm the professor
        jdbcTemplate.update("INSERT INTO reporting.course_organization (course_id, organization_id) VALUES (?, ?)",
                COURSE_NEW, TestOrganizations.OTHER_ORGANIZATION_ID);
        when(teacherMembershipPort.isMember(COURSE_NEW, PROFESSOR, TestOrganizations.ORGANIZATION_ID.toString()))
                .thenReturn(true);

        // WHEN
        ResultActions result = mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", COURSE_NEW));

        // THEN
        result.andExpect(status().isNotFound());
        assertEquals(TestOrganizations.OTHER_ORGANIZATION_ID.toString(), ownerOf(COURSE_NEW));
    }

    @Test
    @DisplayName("A professor gets 404 for a course that does not exist")
    void getTeacherPanel_professorUnknownCourse_returns404() throws Exception {
        // GIVEN
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR, TestOrganizations.ORGANIZATION_ID.toString()))
                .thenReturn(true);

        // WHEN
        ResultActions unknown = mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", UNKNOWN_COURSE));

        // THEN
        unknown.andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("ADMIN reads any course, with only the rows of that course (ADMIN 200)")
    void getTeacherPanel_admin_readsAnyCourseWithOnlyItsRows() throws Exception {
        // GIVEN: ADMIN needs no membership

        // WHEN
        ResultActions result = mockMvc.perform(panelAs(ADMIN, "ADMIN", COURSE_B));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.students.length()").value(1))
                .andExpect(jsonPath("$.students[0].student_id").value("b-green"))
                .andExpect(jsonPath("$.course_approval_rate").value(100.0));
    }

    @Test
    @DisplayName("ADMIN asking for a course without rows gets 404")
    void getTeacherPanel_adminUnknownCourse_returns404() throws Exception {
        // GIVEN: no rows for the course

        // WHEN
        ResultActions result = mockMvc.perform(panelAs(ADMIN, "ADMIN", UNKNOWN_COURSE));

        // THEN
        result.andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Inside a course A scope the database hides course B even if the code asks for it")
    void resolve_professorScopedToCourse_databaseHidesOtherCourses() {
        // GIVEN
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR, TestOrganizations.ORGANIZATION_ID.toString()))
                .thenReturn(true);
        authenticateAs(PROFESSOR, "PROFESSOR");

        // WHEN
        List<Integer> visible = readOnlyTransaction.execute(status -> {
            reportScopeResolver.resolve(COURSE_A);
            return List.of(
                    studentActivitySummaryRepository.findByCourseId(COURSE_A).size(),
                    studentActivitySummaryRepository.findByCourseId(COURSE_B).size());
        });

        // THEN
        assertEquals(List.of(2, 0), visible);
    }

    @Test
    @DisplayName("An organization ADMIN gets only their organization's scope")
    void resolve_adminWithoutCourse_seesOnlyOrganizationCourses() {
        // GIVEN
        authenticateAs(ADMIN, "ADMIN");

        AtomicReference<ReportScope> scope = new AtomicReference<>();

        // WHEN
        Integer visibleRows = readOnlyTransaction.execute(status -> {
            scope.set(reportScopeResolver.resolve(""));
            List<StudentActivitySummary> rows = studentActivitySummaryRepository.findAll();
            return rows.size();
        });

        // THEN
        assertEquals(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID), scope.get());
        assertEquals(3, visibleRows);
    }

    @Test
    @DisplayName("A professor never gets an organization-wide report scope")
    void resolve_professorWithoutCourse_isDenied() {
        // GIVEN
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR, TestOrganizations.ORGANIZATION_ID.toString()))
                .thenReturn(true);
        authenticateAs(PROFESSOR, "PROFESSOR");

        // WHEN
        AccessDeniedException denial = assertThrows(AccessDeniedException.class,
                () -> readOnlyTransaction.execute(status -> reportScopeResolver.resolve("")));

        // THEN
        assertEquals(DENIED_MESSAGE, denial.getMessage());
    }

    @Test
    @DisplayName("The panel of the platform shows every course of the ADMIN's organization and none of another")
    void getPlatformTeacherPanel_admin_returnsOnlyItsOrganizationCourses() throws Exception {
        // GIVEN: a course of another organization, loaded through the superuser that bypasses RLS
        jdbcTemplate.update("INSERT INTO reporting.course_organization (course_id, organization_id) VALUES (?, ?)",
                "CURS-OTHER", TestOrganizations.OTHER_ORGANIZATION_ID);
        jdbcTemplate.update("INSERT INTO reporting.student_activity_summary (organization_id, course_id, student_id, "
                        + "attempts, passed, failed, challenges_passed, challenges_failed, risk_level) "
                        + "VALUES (?, 'CURS-OTHER', 'other-red', 1, 0, 1, 0, 1, 'RED')",
                TestOrganizations.OTHER_ORGANIZATION_ID);

        // WHEN
        ResultActions result = mockMvc.perform(get(PLATFORM_PANEL_PATH)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", ADMIN)
                .header("X-User-Roles", "ADMIN")
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString()));

        // THEN: the three enrollments of courses A and B, ordered by course then student
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.students.length()").value(3))
                .andExpect(jsonPath("$.students[*].student_id", contains("a-green", "a-red", "b-green")))
                .andExpect(jsonPath("$.risk_distribution.RED").value(1));
    }

    private static MockHttpServletRequestBuilder panelAs(String userId, String roles, String courseId) {
        return get(PANEL_PATH, courseId)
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
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private String ownerOf(String courseId) {
        return jdbcTemplate.queryForObject(
                "SELECT organization_id::text FROM reporting.course_organization WHERE course_id = ?",
                String.class, courseId);
    }

    private void registerCourse(String courseId) {
        jdbcTemplate.update("INSERT INTO reporting.course_organization (course_id, organization_id) VALUES (?, ?)",
                courseId, TestOrganizations.ORGANIZATION_ID);
    }

    // passed and failed are settled challenges: the approval rate of the panel
    // reads the challenge counters (V30), and the attempt ones match them here.
    private void insertStudent(String courseId, String studentId, int passed, int failed, String riskLevel) {
        jdbcTemplate.update("INSERT INTO reporting.cohort_roster (organization_id, course_id, student_id) VALUES ('11111111-1111-4111-8111-111111111111', ?, ?)",
                courseId, studentId);
        jdbcTemplate.update("INSERT INTO reporting.student_activity_summary (organization_id, course_id, student_id, attempts, "
                        + "passed, failed, challenges_passed, challenges_failed, risk_level) "
                        + "VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, ?, ?, ?, ?, ?, ?)",
                courseId, studentId, passed + failed, passed, failed, passed, failed, riskLevel);
    }
}
