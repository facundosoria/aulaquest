package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertThresholdRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.AlertEvaluatorServiceImpl;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests on PostgreSQL verifying Row Level Security (RLS) policies
 * and HTTP endpoints for configurable alert thresholds and alerts (HU14, V23).
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("Alerts and Thresholds Row Level Security on PostgreSQL (HU14)")
class AlertRlsIntegrationTest {

    private static final String COURSE_A = "CURS-RLS-A";
    private static final String COURSE_B = "CURS-RLS-B";
    private static final String COURSE_EVAL = "CURS-EVAL-1";

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;
    private final TenantContext tenantContext;
    private final AlertThresholdRepository alertThresholdRepository;
    private final AlertEvaluatorServiceImpl alertEvaluatorService;
    private final TransactionTemplate readOnlyTransaction;

    private MockMvc mockMvc;

    AlertRlsIntegrationTest(final WebApplicationContext webApplicationContext,
                            final JdbcTemplate jdbcTemplate,
                            final TenantContext tenantContext,
                            final AlertThresholdRepository alertThresholdRepository,
                            final AlertEvaluatorServiceImpl alertEvaluatorService,
                            final PlatformTransactionManager transactionManager) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
        this.tenantContext = tenantContext;
        this.alertThresholdRepository = alertThresholdRepository;
        this.alertEvaluatorService = alertEvaluatorService;
        this.readOnlyTransaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction.setReadOnly(true);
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
        jdbcTemplate.update("DELETE FROM reporting.cohort_roster");
        jdbcTemplate.update("DELETE FROM reporting.course_organization");

        registerCourse(COURSE_A);
        registerCourse(COURSE_B);
        registerCourse(COURSE_EVAL);
        registerCourse("CURS-HTTP-1");
        insertThreshold(null, AlertIndicator.FAILURE_RATE, BigDecimal.valueOf(30));
        insertThreshold(COURSE_A, AlertIndicator.FAILURE_RATE, BigDecimal.valueOf(25));
        insertThreshold(COURSE_B, AlertIndicator.HIGH_RISK_STUDENTS_RATE, BigDecimal.valueOf(20));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Scope ALL: sees global thresholds and all course thresholds")
    void findAll_scopeAll_seesGlobalAndAllCourses() {
        readOnlyTransaction.executeWithoutResult(status -> {
            // GIVEN
            tenantContext.apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));

            // WHEN
            final List<AlertThreshold> results = alertThresholdRepository.findAll();

            // THEN
            assertEquals(3, results.size());
        });
    }

    @Test
    @DisplayName("Scope Course A: sees the global and Course A thresholds, but hides Course B")
    void findAll_scopeCourseA_seesGlobalAndCourseA() {
        readOnlyTransaction.executeWithoutResult(status -> {
            // GIVEN
            tenantContext.apply(ReportScope.forCourse(COURSE_A, TestOrganizations.ORGANIZATION_ID));

            // WHEN
            final List<AlertThreshold> results = alertThresholdRepository.findAll();

            // THEN
            assertEquals(2, results.size());
            assertTrue(results.stream().anyMatch(result -> COURSE_A.equals(result.getCourseId())));
            assertTrue(results.stream().anyMatch(result -> result.getCourseId() == null));
        });
    }

    @Test
    @DisplayName("Unset scope: fail-closed hides all rows")
    void findAll_unsetScope_failClosedHidesAll() {
        readOnlyTransaction.executeWithoutResult(status -> {
            // GIVEN: Switch to the RLS role without setting app.current_course
            jdbcTemplate.execute("SELECT set_config('role', '"
                    + ReportingPostgresTestProperties.RLS_ROLE + "', true)");

            // WHEN
            final List<AlertThreshold> results = alertThresholdRepository.findAll();

            // THEN
            assertTrue(results.isEmpty());
        });
    }

    @Test
    @DisplayName("Empty course scope: fail-closed hides all rows including global")
    void findAll_emptyCourseScope_failClosedHidesAll() {
        readOnlyTransaction.executeWithoutResult(status -> {
            // GIVEN: Set empty course string and RLS role (recycled pool connection simulation)
            jdbcTemplate.execute("SELECT set_config('app.current_course', '', true)");
            jdbcTemplate.execute("SELECT set_config('role', '"
                    + ReportingPostgresTestProperties.RLS_ROLE + "', true)");

            // WHEN
            final List<AlertThreshold> results = alertThresholdRepository.findAll();

            // THEN
            assertTrue(results.isEmpty());
        });
    }

    @Test
    @DisplayName("HTTP Admin lifecycle: create, get, edit, delete thresholds")
    void http_adminThresholdCrudLifecycle() throws Exception {
        // GIVEN: Create threshold payload
        final String createJson = """
                {
                    "indicator": "FAILURE_RATE",
                    "course_id": "CURS-HTTP-1",
                    "min_value": 10.00,
                    "max_value": 30.00,
                    "enabled": true
                }
                """;

        // WHEN: Create threshold as ADMIN
        final MvcResult createResult = mockMvc.perform(asAdmin(
                post("/api/backoffice/reports/alert-thresholds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.indicator").value("FAILURE_RATE"))
                .andExpect(jsonPath("$.course_id").value("CURS-HTTP-1"))
                .andReturn();

        final String thresholdId = JsonPath.read(createResult.getResponse().getContentAsString(), "$.id");

        // THEN: Duplicate creation of same indicator and course returns 409 Conflict
        mockMvc.perform(asAdmin(
                post("/api/backoffice/reports/alert-thresholds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson)))
                .andExpect(status().isConflict());

        // WHEN: View threshold by ID
        mockMvc.perform(asAdmin(get("/api/backoffice/reports/alert-thresholds/{id}", thresholdId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(thresholdId))
                .andExpect(jsonPath("$.indicator").value("FAILURE_RATE"))
                .andExpect(jsonPath("$.min_value").value(10.0))
                .andExpect(jsonPath("$.max_value").value(30.0));

        // WHEN: Edit threshold
        final String updateJson = """
                {
                    "indicator": "FAILURE_RATE",
                    "course_id": "CURS-HTTP-1",
                    "min_value": 15.00,
                    "max_value": 35.00,
                    "enabled": true
                }
                """;
        mockMvc.perform(asAdmin(
                put("/api/backoffice/reports/alert-thresholds/{id}", thresholdId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.min_value").value(15.0))
                .andExpect(jsonPath("$.max_value").value(35.0));

        // WHEN: Delete threshold (soft-delete)
        mockMvc.perform(asAdmin(delete("/api/backoffice/reports/alert-thresholds/{id}", thresholdId)))
                .andExpect(status().isNoContent());

        // THEN: Threshold is no longer retrievable
        mockMvc.perform(asAdmin(get("/api/backoffice/reports/alert-thresholds/{id}", thresholdId)))
                .andExpect(status().isNotFound());

        // THEN: Re-creating threshold with same indicator and course succeeds (partial unique index)
        mockMvc.perform(asAdmin(
                post("/api/backoffice/reports/alert-thresholds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson)))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("HTTP Admin evaluate and resolve: triggers alert and resolves it")
    void http_adminEvaluateAndResolveAlert() throws Exception {
        // GIVEN: Read model data with 80% failure rate (8 failed of 10 settled challenges;
        // FAILURE_RATE reads the challenge counters of V30)
        jdbcTemplate.update(
                "INSERT INTO reporting.student_activity_summary (organization_id, course_id, student_id, attempts, failed, "
                        + "challenges_passed, challenges_failed, risk_level) VALUES ('11111111-1111-4111-8111-111111111111', ?, 's1', 10, 8, 2, 8, 'RED')",
                COURSE_EVAL);
        jdbcTemplate.update(
                "INSERT INTO reporting.cohort_roster (organization_id, course_id, student_id, enrolled_at) "
                        + "VALUES ('11111111-1111-4111-8111-111111111111', ?, 's1', now())",
                COURSE_EVAL);

        // Threshold for COURSE_EVAL with max_value 20%
        final String thresholdJson = """
                {
                    "indicator": "FAILURE_RATE",
                    "course_id": "CURS-EVAL-1",
                    "min_value": 0.00,
                    "max_value": 20.00,
                    "enabled": true
                }
                """;
        final MvcResult createThresholdResult = mockMvc.perform(asAdmin(
                post("/api/backoffice/reports/alert-thresholds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(thresholdJson)))
                .andExpect(status().isCreated())
                .andReturn();
        final String evalThresholdId = JsonPath.read(createThresholdResult.getResponse().getContentAsString(), "$.id");

        // WHEN: Trigger evaluation via POST /alerts/evaluate
        mockMvc.perform(asAdmin(post("/api/backoffice/reports/alerts/evaluate")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$[?(@.course_id == 'CURS-EVAL-1')]").exists());

        // WHEN: Retrieve active alerts for COURSE_EVAL
        final MvcResult listResult = mockMvc.perform(asAdmin(
                get("/api/backoffice/reports/alerts")
                        .param("courseId", COURSE_EVAL)
                        .param("status", "ACTIVE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").exists())
                .andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andReturn();

        final String alertId = JsonPath.read(listResult.getResponse().getContentAsString(), "$[0].id");

        // WHEN: Resolve the alert manually
        mockMvc.perform(asAdmin(post("/api/backoffice/reports/alerts/{id}/resolve", alertId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(alertId))
                .andExpect(jsonPath("$.status").value("RESOLVED"));

        // THEN: Invoke direct scheduledEvaluation and assert via JDBC that alert re-triggered as ACTIVE
        alertEvaluatorService.scheduledEvaluation();

        final Integer activeAlertsCount = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM reporting.alert WHERE threshold_id = ?::uuid AND course_id = ? AND status = 'ACTIVE'",
                Integer.class,
                evalThresholdId,
                COURSE_EVAL);
        assertEquals(1, activeAlertsCount);
    }

    private static MockHttpServletRequestBuilder asAdmin(final MockHttpServletRequestBuilder builder) {
        return builder
                .header("X-Principal-Type", "user")
                .header("X-User-Id", "c0c5941e-b886-5f54-944d-cad965f6909f")
                .header("X-User-Roles", "ADMIN")
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
    }

    private void insertThreshold(final String courseId, final AlertIndicator indicator, final BigDecimal maxValue) {
        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbcTemplate.update(
                "INSERT INTO reporting.alert_threshold (organization_id, id, indicator, course_id, min_value, max_value, enabled, created_at, updated_at) "
                        + "VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, ?, ?, ?, true, ?, ?)",
                UUID.randomUUID(), indicator.name(), courseId, BigDecimal.ZERO, maxValue, now, now);
    }

    private void registerCourse(final String courseId) {
        jdbcTemplate.update("INSERT INTO reporting.course_organization (course_id, organization_id) VALUES (?, ?)",
                courseId, TestOrganizations.ORGANIZATION_ID);
    }
}
