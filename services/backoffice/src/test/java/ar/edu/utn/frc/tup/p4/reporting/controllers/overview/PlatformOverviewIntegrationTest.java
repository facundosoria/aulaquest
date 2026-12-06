package ar.edu.utn.frc.tup.p4.reporting.controllers.overview;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Platform overview (B3) end to end on PostgreSQL: the aggregate queries, the
 * PAR-18 seed of V2 (5 students), the row level security of the read model
 * and the ADMIN-only door.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("Platform overview on PostgreSQL (B3)")
class PlatformOverviewIntegrationTest {

    private static final String OVERVIEW_URL = "/api/backoffice/reports/platform/overview";

    private static final String COURSE_A = "CURS-OVW-A";

    private static final String COURSE_B = "CURS-OVW-B";

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private final WebApplicationContext webApplicationContext;

    private final JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;

    PlatformOverviewIntegrationTest(final WebApplicationContext webApplicationContext,
                                    final JdbcTemplate jdbcTemplate) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
    }

    @DynamicPropertySource
    static void registerPostgres(final DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        jdbcTemplate.update("DELETE FROM reporting.alert");
        jdbcTemplate.update("DELETE FROM reporting.alert_threshold");
        jdbcTemplate.update("DELETE FROM reporting.student_activity_summary");
    }

    @Test
    @DisplayName("Aggregates the read model and the active alerts, with no course or student in the body")
    void getPlatformOverview_enoughStudents_aggregatesEveryBlock() throws Exception {
        // GIVEN: six students, s1 enrolled in both courses (seven enrollments)
        insertSummary(COURSE_A, "stu-ovw-1", "GREEN", "2 days", 4, 1);
        insertSummary(COURSE_A, "stu-ovw-2", "GREEN", "3 days", 3, 0);
        insertSummary(COURSE_A, "stu-ovw-3", "YELLOW", "10 days", 1, 2);
        insertSummary(COURSE_A, "stu-ovw-4", "RED", "40 days", 0, 3);
        insertSummary(COURSE_B, "stu-ovw-1", "GREEN", "1 day", 2, 0);
        insertSummary(COURSE_B, "stu-ovw-5", "RED", "20 days", 0, 1);
        insertSummary(COURSE_B, "stu-ovw-6", "GREEN", null, 0, 0);
        final UUID failureThreshold = insertThreshold(COURSE_A, "FAILURE_RATE");
        final UUID dropoutThreshold = insertThreshold(COURSE_B, "DROPOUT_RATE");
        insertAlert(failureThreshold, "FAILURE_RATE", COURSE_A, "ACTIVE");
        insertAlert(failureThreshold, "FAILURE_RATE", COURSE_B, "ACTIVE");
        insertAlert(failureThreshold, "FAILURE_RATE", COURSE_A, "RESOLVED");
        insertAlert(dropoutThreshold, "DROPOUT_RATE", COURSE_B, "ACTIVE");

        // WHEN / THEN: 10 passed of 17 resolved is 58.8 %
        mockMvc.perform(asRole(get(OVERVIEW_URL), "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generated_at").exists())
                .andExpect(jsonPath("$.freshness.threshold_minutes").exists())
                .andExpect(jsonPath("$.risk_distribution.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.risk_distribution.enrollments").value(7))
                .andExpect(jsonPath("$.risk_distribution.levels.GREEN").value(4))
                .andExpect(jsonPath("$.risk_distribution.levels.YELLOW").value(1))
                .andExpect(jsonPath("$.risk_distribution.levels.RED").value(2))
                .andExpect(jsonPath("$.active_students.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.active_students.students").value(6))
                .andExpect(jsonPath("$.active_students.last_seven_days").value(2))
                .andExpect(jsonPath("$.active_students.last_thirty_days").value(4))
                .andExpect(jsonPath("$.approval_rate.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.approval_rate.pct").value(58.8))
                .andExpect(jsonPath("$.approval_rate.resolved_challenges").value(17))
                .andExpect(jsonPath("$.open_alerts.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.open_alerts.total").value(3))
                .andExpect(jsonPath("$.open_alerts.by_indicator.FAILURE_RATE").value(2))
                .andExpect(jsonPath("$.open_alerts.by_indicator.DROPOUT_RATE").value(1))
                .andExpect(content().string(not(containsString("CURS-OVW"))))
                .andExpect(content().string(not(containsString("stu-ovw"))));
    }

    @Test
    @DisplayName("Fewer students than PAR-18 hides the student blocks but still shows the open alerts")
    void getPlatformOverview_belowMinimumSample_hidesTheStudentBlocks() throws Exception {
        // GIVEN: four students, one fewer than the PAR-18 seed
        insertSummary(COURSE_A, "stu-ovw-1", "GREEN", "1 day", 1, 0);
        insertSummary(COURSE_A, "stu-ovw-2", "RED", "1 day", 0, 1);
        insertSummary(COURSE_B, "stu-ovw-3", "GREEN", "1 day", 1, 0);
        insertSummary(COURSE_B, "stu-ovw-4", "YELLOW", "1 day", 1, 1);
        insertAlert(insertThreshold(COURSE_A, "FAILURE_RATE"), "FAILURE_RATE", COURSE_A, "ACTIVE");

        // WHEN / THEN
        mockMvc.perform(asRole(get(OVERVIEW_URL), "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.risk_distribution.status").value("INSUFFICIENT_SAMPLE"))
                .andExpect(jsonPath("$.risk_distribution.levels").value(nullValue()))
                .andExpect(jsonPath("$.active_students.status").value("INSUFFICIENT_SAMPLE"))
                .andExpect(jsonPath("$.active_students.students").value(nullValue()))
                .andExpect(jsonPath("$.approval_rate.status").value("INSUFFICIENT_SAMPLE"))
                .andExpect(jsonPath("$.approval_rate.pct").value(nullValue()))
                .andExpect(jsonPath("$.open_alerts.total").value(1));
    }

    @Test
    @DisplayName("An empty platform is NO_DATA for the students and a real zero for the alerts")
    void getPlatformOverview_emptyPlatform_isNoDataAndZeroAlerts() throws Exception {
        // GIVEN: nothing ingested yet

        // WHEN / THEN
        mockMvc.perform(asRole(get(OVERVIEW_URL), "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.risk_distribution.status").value("NO_DATA"))
                .andExpect(jsonPath("$.active_students.status").value("NO_DATA"))
                .andExpect(jsonPath("$.approval_rate.status").value("NO_DATA"))
                .andExpect(jsonPath("$.open_alerts.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.open_alerts.total").value(0))
                .andExpect(jsonPath("$.open_alerts.by_indicator").isEmpty());
    }

    @Test
    @DisplayName("A PROFESSOR gets 403: the overview is ADMIN only")
    void getPlatformOverview_professor_returns403() throws Exception {
        // GIVEN
        insertSummary(COURSE_A, "stu-ovw-1", "GREEN", "1 day", 1, 0);

        // WHEN / THEN
        mockMvc.perform(asRole(get(OVERVIEW_URL), "PROFESSOR"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    private static MockHttpServletRequestBuilder asRole(final MockHttpServletRequestBuilder builder,
                                                        final String role) {
        return builder
                .header("X-Principal-Type", "user")
                .header("X-User-Id", "8b663d72-cdc7-5e9e-b402-5bac56bcc24a")
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", role);
    }

    private void insertSummary(final String courseId, final String studentId, final String riskLevel,
                               final String lastActivityAgo, final int passed, final int failed) {
        jdbcTemplate.update(
                "INSERT INTO reporting.student_activity_summary (organization_id, course_id, student_id, last_activity_at, "
                        + "attempts, challenges_passed, challenges_failed, risk_level) "
                        + "VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, now() - CAST(? AS interval), ?, ?, ?, ?)",
                courseId, studentId, lastActivityAgo, passed + failed, passed, failed, riskLevel);
    }

    private UUID insertThreshold(final String courseId, final String indicator) {
        final UUID id = UUID.randomUUID();
        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbcTemplate.update(
                "INSERT INTO reporting.alert_threshold (organization_id, id, indicator, course_id, min_value, max_value, enabled, "
                        + "created_at, updated_at) VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, ?, ?, ?, true, ?, ?)",
                id, indicator, courseId, BigDecimal.ZERO, BigDecimal.TEN, now, now);
        return id;
    }

    private void insertAlert(final UUID thresholdId, final String indicator, final String courseId,
                             final String status) {
        jdbcTemplate.update(
                "INSERT INTO reporting.alert (organization_id, id, threshold_id, indicator, course_id, current_value, status) "
                        + "VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), thresholdId, indicator, courseId, BigDecimal.valueOf(50), status);
    }
}
