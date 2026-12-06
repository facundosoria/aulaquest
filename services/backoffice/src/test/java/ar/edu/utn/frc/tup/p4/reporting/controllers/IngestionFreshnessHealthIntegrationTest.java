package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cross-testing of Bruno's S3-18 (BE #200, HU21) on a real PostgreSQL migrated by Flyway.
 * The unit and repository tests of the monitor run on H2 with mocks, so what they cannot
 * prove is proven here through the real endpoint and Spring Security chain: the grouped
 * query over timestamptz columns, the hour window, the counters read from
 * reporting.ingestion_counter, PAR-23 read from the database and the wire format.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("S3-18 ingestion health on PostgreSQL (cross-testing Bruno)")
class IngestionFreshnessHealthIntegrationTest {

    private static final String FRESHNESS_URL = "/api/backoffice/reports/health/freshness";
    private static final String ADMIN_ID = "3f2c1a9e-7b4d-4e8a-9c21-5d6f0a1b2c3d";
    private static final String PAR_23 = "PAR-23";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private String originalPar23;

    IngestionFreshnessHealthIntegrationTest(WebApplicationContext webApplicationContext, JdbcTemplate jdbcTemplate) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
    }

    /**
     * Empties the monitor tables (TRUNCATE does not fire the append-only row trigger) and
     * remembers PAR-23 so a test can change it.
     */
    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        jdbcTemplate.execute("TRUNCATE reporting.ingested_event, reporting.ingestion_counter");
        originalPar23 = jdbcTemplate.queryForObject(
                "SELECT value::text FROM administration.global_parameter WHERE param_key = ?", String.class, PAR_23);
    }

    @AfterEach
    void restorePar23() {
        if (originalPar23 != null) {
            jdbcTemplate.update("UPDATE administration.global_parameter SET value = ?::jsonb WHERE param_key = ?",
                    originalPar23, PAR_23);
        }
    }

    @Test
    @DisplayName("Tenant isolation: an organization without activity does not see the counters of another one")
    void getFreshness_organizationWithoutActivity_doesNotSeeOtherOrganizations() throws Exception {
        // GIVEN platform counters and events that belong to the first organization only
        insertCounter("T02", 182, 5, 311, 2);
        insertEvents("T02", 3, 2);

        // WHEN / THEN the second organization sees every source with zero and no last event
        mockMvc.perform(asOrganization(get(FRESHNESS_URL), TestOrganizations.OTHER_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].source_team").value("T02"))
                .andExpect(jsonPath("$[0].events_processed").value(0))
                .andExpect(jsonPath("$[0].dead_lettered").value(0))
                .andExpect(jsonPath("$[0].duplicates_discarded").value(0))
                .andExpect(jsonPath("$[0].events_last_hour").value(0))
                .andExpect(jsonPath("$[0].last_event_at").doesNotExist())
                .andExpect(jsonPath("$[0].minutes_since_last_event").doesNotExist());

        // AND the organization that owns the events sees only them, not the platform totals
        mockMvc.perform(asOrganization(get(FRESHNESS_URL), TestOrganizations.ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].events_processed").value(3))
                .andExpect(jsonPath("$[0].events_last_hour").value(3))
                .andExpect(jsonPath("$[0].dead_lettered").value(0));
    }

    @Test
    @DisplayName("A source with 2 of 10 events in the DLT is DEGRADED with ratio 0.2000 in snake_case")
    void getFreshness_sourceWithDeadLetters_returnsRatioAndDegradedInSnakeCase() throws Exception {
        // GIVEN T03 with 8 processed, 1 duplicate and 2 dead lettered, last event 2 minutes ago
        insertCounter("T03", 8, 1, 2, 2);
        insertEvents("T03", 8, 5);

        // WHEN
        MvcResult result = mockMvc.perform(asUser(get(FRESHNESS_URL), "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].source_team").value("T03"))
                .andExpect(jsonPath("$[0].events_processed").value(8))
                .andExpect(jsonPath("$[0].duplicates_discarded").value(1))
                .andExpect(jsonPath("$[0].dead_lettered").value(2))
                .andExpect(jsonPath("$[0].events_last_hour").value(8))
                .andExpect(jsonPath("$[0].error_ratio").value(0.2))
                .andExpect(jsonPath("$[0].health_status").value("DEGRADED"))
                .andExpect(jsonPath("$[0].stale").value(false))
                .andExpect(jsonPath("$[0].threshold_minutes").value(15))
                .andReturn();

        // THEN the ratio travels with its four decimals, not as 0.2
        assertThat(result.getResponse().getContentAsString()).contains("\"error_ratio\":0.2000");
    }

    @Test
    @DisplayName("Only the events received within the last hour are counted, whatever the older ones")
    void getFreshness_eventsAroundTheHourWindow_countsOnlyTheLastHour() throws Exception {
        // GIVEN 3 events 59 minutes ago and 2 events 61 minutes ago
        insertCounter("T03", 5, 0, 0, 59);
        insertEvents("T03", 3, 59);
        insertEvents("T03", 2, 61);

        // WHEN / THEN
        mockMvc.perform(asUser(get(FRESHNESS_URL), "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].events_last_hour").value(3));
    }

    @Test
    @DisplayName("The count is per source: a team with only old events or none gets 0, sorted by team")
    void getFreshness_eventsOfSeveralTeams_countsPerTeamAndZeroForTheSilentOne() throws Exception {
        // GIVEN T04 without events, T02 with 2 recent ones, T03 with only 3 events from 2 hours ago
        insertCounter("T04", 0, 0, 0, null);
        insertCounter("T02", 2, 0, 0, 1);
        insertCounter("T03", 3, 0, 0, 120);
        insertEvents("T02", 2, 1);
        insertEvents("T03", 3, 120);

        // WHEN / THEN
        mockMvc.perform(asUser(get(FRESHNESS_URL), "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].source_team", contains("T02", "T03", "T04")))
                .andExpect(jsonPath("$[0].events_last_hour").value(2))
                .andExpect(jsonPath("$[1].events_last_hour").value(0))
                .andExpect(jsonPath("$[2].events_last_hour").value(0));
    }

    @ParameterizedTest(name = "{0} processed + {1} DLT = {2} -> {3}")
    @CsvSource({
            "95, 5, 0.05, HEALTHY",
            "9499, 501, 0.0501, DEGRADED",
            "0, 0, 0, HEALTHY",
            "0, 3, 1, DEGRADED",
            "94999, 5001, 0.05, HEALTHY"
    })
    @DisplayName("The semaphore flips above 5% and compares the rounded ratio (5001 of 100000 shows 0.0500 and stays HEALTHY)")
    void getFreshness_ratioAroundTheThreshold_setsTheHealthStatus(long processed, long deadLettered,
            double expectedRatio, String expectedStatus) throws Exception {
        // GIVEN a fresh source with those counters
        insertCounter("T03", processed, 0, deadLettered, 1);

        // WHEN / THEN
        mockMvc.perform(asUser(get(FRESHNESS_URL), "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].error_ratio").value(expectedRatio))
                .andExpect(jsonPath("$[0].health_status").value(expectedStatus));
    }

    @Test
    @DisplayName("Duplicates are redeliveries: a thousand of them do not make a source DEGRADED")
    void getFreshness_onlyDuplicates_doNotCountAsErrors() throws Exception {
        // GIVEN 10 processed, 1000 duplicates, no DLT
        insertCounter("T03", 10, 1000, 0, 1);

        // WHEN / THEN
        mockMvc.perform(asUser(get(FRESHNESS_URL), "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].error_ratio").value(0.0))
                .andExpect(jsonPath("$[0].health_status").value("HEALTHY"));
    }

    @ParameterizedTest(name = "last event {0} min ago, {1} processed, {2} DLT")
    @CsvSource({
            "16, 100, 0",
            "45, 5, 5",
            "600, 0, 0"
    })
    @DisplayName("A late source is STALE even when its error ratio would also make it DEGRADED")
    void getFreshness_lateSource_isStaleBeforeDegraded(int minutesAgo, long processed, long deadLettered)
            throws Exception {
        // GIVEN
        insertCounter("T03", processed, 0, deadLettered, minutesAgo);

        // WHEN / THEN
        mockMvc.perform(asUser(get(FRESHNESS_URL), "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].stale").value(true))
                .andExpect(jsonPath("$[0].health_status").value("STALE"));
    }

    @Test
    @DisplayName("A source that never published is STALE with no minutes since its last event")
    void getFreshness_sourceThatNeverPublished_isStaleWithoutMinutes() throws Exception {
        // GIVEN a counter row with a null last_event_at
        insertCounter("T09", 0, 0, 0, null);

        // WHEN / THEN
        mockMvc.perform(asUser(get(FRESHNESS_URL), "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].last_event_at").doesNotExist())
                .andExpect(jsonPath("$[0].minutes_since_last_event").doesNotExist())
                .andExpect(jsonPath("$[0].stale").value(true))
                .andExpect(jsonPath("$[0].health_status").value("STALE"));
    }

    @Test
    @DisplayName("The threshold itself is still fresh: 15 minutes is HEALTHY and 16 is STALE")
    void getFreshness_lastEventAtTheThreshold_isStillFresh() throws Exception {
        // GIVEN T03 whose last event is exactly the seeded PAR-23 of 15 minutes old, and T04 one minute older
        insertCounter("T03", 10, 0, 0, 15);
        insertCounter("T04", 10, 0, 0, 16);

        // WHEN / THEN
        mockMvc.perform(asUser(get(FRESHNESS_URL), "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].source_team").value("T03"))
                .andExpect(jsonPath("$[0].stale").value(false))
                .andExpect(jsonPath("$[0].health_status").value("HEALTHY"))
                .andExpect(jsonPath("$[1].source_team").value("T04"))
                .andExpect(jsonPath("$[1].stale").value(true))
                .andExpect(jsonPath("$[1].health_status").value("STALE"));
    }

    @Test
    @DisplayName("The staleness threshold is the PAR-23 stored in the database, not a constant")
    void getFreshness_par23Changed_usesTheThresholdOfTheDatabase() throws Exception {
        // GIVEN last event 30 minutes ago and the seeded PAR-23 of 15
        insertCounter("T03", 10, 0, 0, 30);
        mockMvc.perform(asUser(get(FRESHNESS_URL), "ADMIN"))
                .andExpect(jsonPath("$[0].threshold_minutes").value(15))
                .andExpect(jsonPath("$[0].health_status").value("STALE"));

        // WHEN PAR-23 goes to 60
        jdbcTemplate.update("UPDATE administration.global_parameter SET value = '60'::jsonb WHERE param_key = ?",
                PAR_23);

        // THEN the same source is fresh against the new threshold
        mockMvc.perform(asUser(get(FRESHNESS_URL), "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].threshold_minutes").value(60))
                .andExpect(jsonPath("$[0].stale").value(false))
                .andExpect(jsonPath("$[0].health_status").value("HEALTHY"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "STUDENT", "GESTOR"})
    @DisplayName("Only an ADMIN reads the monitor: other roles get 403 without any data")
    void getFreshness_roleOtherThanAdmin_returns403(String role) throws Exception {
        // GIVEN data that must not leak
        insertCounter("T03", 8, 0, 2, 1);

        // WHEN / THEN
        mockMvc.perform(asUser(get(FRESHNESS_URL), role))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$[0].source_team").doesNotExist());
    }

    /** A platform caller: no organization header, so it reads the platform-wide counters. */
    private static MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder request, String role) {
        return request
                .header("X-Principal-Type", "user")
                .header("X-User-Id", ADMIN_ID)
                .header("X-User-Roles", role);
    }

    private static MockHttpServletRequestBuilder asOrganization(MockHttpServletRequestBuilder request, UUID organizationId) {
        return asUser(request, "ADMIN")
                .header(OrganizationContext.ORGANIZATION_HEADER, organizationId.toString());
    }

    /**
     * Inserts the counters of a source.
     *
     * @param minutesSinceLastEvent age of the last event in minutes, null when it never published
     */
    private void insertCounter(String sourceTeam, long processed, long duplicates, long deadLettered,
            Integer minutesSinceLastEvent) {
        Timestamp lastEventAt = minutesSinceLastEvent == null ? null : minutesAgo(minutesSinceLastEvent);
        jdbcTemplate.update("INSERT INTO reporting.ingestion_counter (source_team, events_processed,"
                        + " duplicates_discarded, dead_lettered, last_event_at) VALUES (?, ?, ?, ?, ?)",
                sourceTeam, processed, duplicates, deadLettered, lastEventAt);
    }

    /** Instant computed on the JVM clock, the one production uses, not on the database one. */
    private static Timestamp minutesAgo(int minutes) {
        return Timestamp.from(Instant.now().minus(Duration.ofMinutes(minutes)));
    }

    /** Inserts accepted events received the given minutes ago. */
    private void insertEvents(String sourceTeam, int count, int minutesAgo) {
        for (int index = 0; index < count; index++) {
            jdbcTemplate.update("INSERT INTO reporting.ingested_event (event_id, source_team, topic, event_type,"
                            + " producer, occurred_at, received_at, payload, organization_id)"
                            + " VALUES (?, ?, ?, 'TEST_EVENT', 'it', now(), ?, '{}'::jsonb, ?)",
                    sourceTeam + "-" + minutesAgo + "-" + index, sourceTeam, "tests." + sourceTeam,
                    minutesAgo(minutesAgo), TestOrganizations.ORGANIZATION_ID);
        }
    }
}
