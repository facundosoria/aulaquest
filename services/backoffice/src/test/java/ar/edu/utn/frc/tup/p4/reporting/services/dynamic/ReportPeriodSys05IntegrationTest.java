package ar.edu.utn.frc.tup.p4.reporting.services.dynamic;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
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
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cross-testing of Joaquin's S3-22 (ReportPeriodResolver: 422 PERIOD_TOO_SHORT, reading SYS-05 with a
 * fallback) through POST /reports/run on a real PostgreSQL migrated by Flyway. The unit test of the
 * resolver fixes the limits with ReportEngineProperties; this class checks what it cannot see: the
 * HTTP contract of the three period refusals, the 7 and 180 day boundaries on the real endpoint, and
 * above all that the limits an admin saves in SYS-05 are the ones the report engine applies.
 * Every test that changes SYS-05 puts it back in an AfterEach, so the next one sees the Flyway seed.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = AutowireMode.ALL)
@Tag("integration")
@DisplayName("S3-22 report period limits and SYS-05 over HTTP on PostgreSQL (cross-testing Joaquin)")
class ReportPeriodSys05IntegrationTest {

    private static final String RUN_PATH = "/api/backoffice/reports/run";
    private static final String ADMIN = "6398e31d-a22d-5d66-8a10-6380b5fd5dcb";

    private static final String SYS_05 = "SYS-05";
    private static final String SYS_05_SEED = "{\"min_days\": 7, \"default_days\": 30, \"max_days\": 180}";
    private static final String WRITE_SYS_05_SQL =
            "UPDATE administration.system_setting SET value = ? WHERE setting_key = ?";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Courses service membership: not used by an ADMIN, but the context needs the bean. */
    @MockitoBean
    private TeacherMembershipPort teacherMembershipPort;

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;

    ReportPeriodSys05IntegrationTest(WebApplicationContext webApplicationContext, JdbcTemplate jdbcTemplate) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
    }

    /** Puts SYS-05 back as the seed leaves it, whatever the test did to it. */
    @AfterEach
    void restoreSys05() {
        jdbcTemplate.update(WRITE_SYS_05_SQL, SYS_05_SEED, SYS_05);
    }

    // ------------------------------------------------------------------
    // The limits of the seed, on the real endpoint
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "{0} days is refused")
    @CsvSource({"1, 2026-09-01, 2026-09-01", "6, 2026-09-01, 2026-09-06"})
    @DisplayName("A period shorter than 7 days answers 422 PERIOD_TOO_SHORT with the days and the minimum")
    void run_periodShorterThanMinimum_answers422WithTheContract(int days, String from, String to)
            throws Exception {
        // GIVEN SYS-05 as the seed leaves it (minimum 7)
        // WHEN an ADMIN asks for a period of fewer days, both ends included
        ResultActions result = mockMvc.perform(runAs(ADMIN, "ADMIN", bodyOf(from, to)));

        // THEN it is a 422 that names PERIOD_TOO_SHORT and carries the figures
        result.andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.code").value("BACKOFFICE_REPORT_PERIOD_INVALID"))
                .andExpect(jsonPath("$.message", containsString("PERIOD_TOO_SHORT")))
                .andExpect(jsonPath("$.params.days").value(days))
                .andExpect(jsonPath("$.params.min").value(7));
    }

    @Test
    @DisplayName("A period of exactly 7 days is accepted: both ends count")
    void run_periodOfExactlyMinimum_answers200() throws Exception {
        // GIVEN SYS-05 as the seed leaves it
        // WHEN the period goes from the 1st to the 7th of the month
        ResultActions result = mockMvc.perform(runAs(ADMIN, "ADMIN", bodyOf("2026-09-01", "2026-09-07")));

        // THEN
        result.andExpect(status().isOk());
    }

    @Test
    @DisplayName("A period of exactly 180 days is accepted and one of 181 answers 422 with a code of its own")
    void run_periodAroundMaximum_acceptsTheLimitAndRefusesTheNextDay() throws Exception {
        // GIVEN SYS-05 as the seed leaves it (maximum 180)
        // WHEN the period covers 180 days
        ResultActions atLimit = mockMvc.perform(runAs(ADMIN, "ADMIN", bodyOf("2026-01-01", "2026-06-29")));
        // WHEN the period covers 181 days
        ResultActions overLimit = mockMvc.perform(runAs(ADMIN, "ADMIN", bodyOf("2026-01-01", "2026-06-30")));

        // THEN the limit is accepted and the next day is not, with the code of "too long"
        atLimit.andExpect(status().isOk());
        overLimit.andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("BACKOFFICE_REPORT_PERIOD_TOO_LONG"))
                .andExpect(jsonPath("$.params.days").value(181))
                .andExpect(jsonPath("$.params.max").value(180));
    }

    @Test
    @DisplayName("A period that ends before it starts answers 400, not the 422 of the limits")
    void run_endBeforeStart_answers400() throws Exception {
        // GIVEN SYS-05 as the seed leaves it
        // WHEN the end is before the start
        ResultActions result = mockMvc.perform(runAs(ADMIN, "ADMIN", bodyOf("2026-09-10", "2026-09-01")));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", containsString("must not end before it starts")));
    }

    @Test
    @DisplayName("A report without dates uses the default period and is accepted")
    void run_withoutDates_usesTheDefaultPeriod() throws Exception {
        // GIVEN SYS-05 as the seed leaves it
        // WHEN no dates are sent
        ResultActions result = mockMvc.perform(runAs(ADMIN, "ADMIN",
                "{\"config\": {\"metrics\": [\"WEEKLY_ACTIVITY\"], \"group_by\": [\"COURSE\"]}}"));

        // THEN the default period (30 days up to today) satisfies the limits
        result.andExpect(status().isOk());
    }

    // ------------------------------------------------------------------
    // SYS-05 is the source of the limits
    // ------------------------------------------------------------------

    @Test
    @DisplayName("When an admin raises min_days in SYS-05 to 10, a period of 8 days answers 422")
    void run_minDaysRaisedInSys05_isTheLimitThatApplies() throws Exception {
        // GIVEN an admin that saved min_days = 10 in SYS-05
        jdbcTemplate.update(WRITE_SYS_05_SQL, "{\"min_days\": 10, \"default_days\": 30, \"max_days\": 180}", SYS_05);

        // WHEN a report asks for 8 days, which the seed accepts
        ResultActions result = mockMvc.perform(runAs(ADMIN, "ADMIN", bodyOf("2026-09-01", "2026-09-08")));

        // THEN the limit saved in SYS-05 is the one applied
        result.andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message", containsString("PERIOD_TOO_SHORT")))
                .andExpect(jsonPath("$.params.min").value(10));
    }

    @Test
    @DisplayName("When an admin lowers max_days in SYS-05 to 20, a period of 21 days answers 422 TOO_LONG")
    void run_maxDaysLoweredInSys05_isTheLimitThatApplies() throws Exception {
        // GIVEN an admin that saved max_days = 20 in SYS-05
        jdbcTemplate.update(WRITE_SYS_05_SQL, "{\"min_days\": 7, \"default_days\": 14, \"max_days\": 20}", SYS_05);

        // WHEN a report asks for 21 days, which the seed accepts
        ResultActions result = mockMvc.perform(runAs(ADMIN, "ADMIN", bodyOf("2026-09-01", "2026-09-21")));

        // THEN the limit saved in SYS-05 is the one applied
        result.andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("BACKOFFICE_REPORT_PERIOD_TOO_LONG"))
                .andExpect(jsonPath("$.params.max").value(20));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static String bodyOf(String from, String to) {
        return "{\"config\": {\"metrics\": [\"WEEKLY_ACTIVITY\"], \"group_by\": [\"COURSE\"], "
                + "\"from\": \"" + from + "\", \"to\": \"" + to + "\"}}";
    }

    private static MockHttpServletRequestBuilder runAs(String userId, String roles, String body) {
        return post(RUN_PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", userId)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", roles);
    }
}
