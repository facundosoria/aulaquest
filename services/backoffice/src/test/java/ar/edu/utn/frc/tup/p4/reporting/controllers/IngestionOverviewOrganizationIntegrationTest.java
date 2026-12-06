package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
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

import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The ingestion overview through the real endpoint and the Spring Security chain, on a PostgreSQL
 * migrated by Flyway: an organization account only sees the events and failures of its own
 * organization, and the platform keeps the platform-wide counts.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("Ingestion overview scoped to the organization on PostgreSQL")
class IngestionOverviewOrganizationIntegrationTest {

    private static final String OVERVIEW_URL = "/api/backoffice/reports/ingestion/overview";
    private static final String ADMIN_ID = "3f2c1a9e-7b4d-4e8a-9c21-5d6f0a1b2c3d";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;

    IngestionOverviewOrganizationIntegrationTest(WebApplicationContext webApplicationContext,
            JdbcTemplate jdbcTemplate) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
    }

    /** Empties the monitor tables (TRUNCATE does not fire the append-only row trigger). */
    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        jdbcTemplate.execute("TRUNCATE reporting.ingested_event, reporting.ingestion_counter,"
                + " reporting.ingestion_failure");
    }

    @Test
    @DisplayName("Each organization sees its own events and failures; the platform sees the sum")
    void overview_eachOrganization_seesOnlyItsRows() throws Exception {
        // GIVEN: the first organization has 3 T03 events and 2 failures (1 open, 1 recovered), the second
        // one has 1 T03 event and 1 open failure, and one failure belongs to no organization
        insertEvents("T03", 3, TestOrganizations.ORGANIZATION_ID);
        insertEvents("T03", 1, TestOrganizations.OTHER_ORGANIZATION_ID);
        insertFailure("T03", TestOrganizations.ORGANIZATION_ID, "FAILED");
        insertFailure("T03", TestOrganizations.ORGANIZATION_ID, "RECOVERED");
        insertFailure("T03", TestOrganizations.OTHER_ORGANIZATION_ID, "FAILED");
        insertFailure("T03", null, "FAILED");

        // WHEN / THEN: the first organization
        mockMvc.perform(asOrganization(get(OVERVIEW_URL), TestOrganizations.ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events_processed").value(3))
                .andExpect(jsonPath("$.open_failures").value(1))
                .andExpect(jsonPath("$.recovered_failures").value(1))
                .andExpect(jsonPath("$.sources[?(@.source_team == 'T03')].total_processed").value(contains(3)));

        // AND the second organization
        mockMvc.perform(asOrganization(get(OVERVIEW_URL), TestOrganizations.OTHER_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events_processed").value(1))
                .andExpect(jsonPath("$.open_failures").value(1))
                .andExpect(jsonPath("$.recovered_failures").value(0));

        // AND the platform sums every organization and also sees the failure without organization
        mockMvc.perform(asPlatform(get(OVERVIEW_URL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events_processed").value(4))
                .andExpect(jsonPath("$.open_failures").value(3))
                .andExpect(jsonPath("$.recovered_failures").value(1));
    }

    @Test
    @DisplayName("An organization without events or failures sees zeros, not the figures of another one")
    void overview_organizationWithoutActivity_seesZeros() throws Exception {
        // GIVEN: only the first organization has activity
        insertEvents("T03", 3, TestOrganizations.ORGANIZATION_ID);
        insertFailure("T03", TestOrganizations.ORGANIZATION_ID, "FAILED");

        // WHEN / THEN
        mockMvc.perform(asOrganization(get(OVERVIEW_URL), TestOrganizations.OTHER_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events_processed").value(0))
                .andExpect(jsonPath("$.failures").value(0))
                .andExpect(jsonPath("$.last_processed_at").doesNotExist());
    }

    private static MockHttpServletRequestBuilder asPlatform(MockHttpServletRequestBuilder request) {
        return request
                .header("X-Principal-Type", "user")
                .header("X-User-Id", ADMIN_ID)
                .header("X-User-Roles", "ADMIN");
    }

    private static MockHttpServletRequestBuilder asOrganization(MockHttpServletRequestBuilder request,
            UUID organizationId) {
        return asPlatform(request).header(OrganizationContext.ORGANIZATION_HEADER, organizationId.toString());
    }

    private void insertEvents(String sourceTeam, int count, UUID organizationId) {
        for (int index = 0; index < count; index++) {
            jdbcTemplate.update("INSERT INTO reporting.ingested_event (event_id, source_team, topic, event_type,"
                            + " producer, occurred_at, received_at, payload, organization_id)"
                            + " VALUES (?, ?, ?, 'TEST_EVENT', 'it', now(), ?, '{}'::jsonb, ?)",
                    organizationId + "-" + index, sourceTeam, "tests." + sourceTeam, minutesAgo(5), organizationId);
        }
    }

    private void insertFailure(String sourceTeam, UUID organizationId, String status) {
        boolean recovered = "RECOVERED".equals(status);
        jdbcTemplate.update("INSERT INTO reporting.ingestion_failure (source_team, topic, kafka_partition,"
                        + " kafka_offset, consumer, stage, reason_code, dead_lettered, attempts, status, failed_at,"
                        + " recovered_at, organization_id) VALUES (?, ?, 0, ?, 'it-consumer', 'PROCESSING',"
                        + " 'PROCESSING_ERROR', FALSE, 1, ?, ?, ?, ?)",
                sourceTeam, "tests." + sourceTeam, System.nanoTime(), status, minutesAgo(10),
                recovered ? minutesAgo(5) : null, organizationId);
    }

    /** Instant computed on the JVM clock, the one production uses, not on the database one. */
    private static Timestamp minutesAgo(int minutes) {
        return Timestamp.from(Instant.now().minus(Duration.ofMinutes(minutes)));
    }
}
