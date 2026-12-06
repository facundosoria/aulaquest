package ar.edu.utn.frc.tup.p4.reporting.repositories;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the attested registration of an organization against the real PostgreSQL schema: the insert
 * is idempotent, never rewrites an existing row and always loses against a lifecycle fact from Users.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Integration tests for the attested registration in OrganizationStatusRepository")
class OrganizationStatusRepositoryIntegrationTest {

    private static final String STATUS_SQL =
            "SELECT status FROM reporting.organization_status WHERE organization_id = ?";
    private static final String TIMESTAMP_SQL =
            "SELECT event_timestamp FROM reporting.organization_status WHERE organization_id = ?";
    private static final String COUNT_SQL =
            "SELECT count(*) FROM reporting.organization_status WHERE organization_id = ?";

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private static JdbcTemplate jdbcTemplate;
    private static OrganizationStatusRepository repository;

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("administration", "reporting")
                .defaultSchema("administration")
                .locations("classpath:db/migration")
                .load()
                .migrate();
        jdbcTemplate = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        repository = new OrganizationStatusRepository(jdbcTemplate);
    }

    private static Instant timestampOf(UUID organizationId) {
        Timestamp stored = jdbcTemplate.queryForObject(TIMESTAMP_SQL, Timestamp.class, organizationId);
        return stored.toInstant();
    }

    private static String statusOf(UUID organizationId) {
        return jdbcTemplate.queryForObject(STATUS_SQL, String.class, organizationId);
    }

    @Test
    @DisplayName("An unknown organization is stored as ACTIVE with the epoch timestamp")
    void registerIfAbsent_newOrganization_insertsActiveWithEpoch() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();

        // WHEN
        repository.registerIfAbsent(organizationId);

        // THEN
        assertEquals("ACTIVE", statusOf(organizationId));
        assertEquals(Instant.EPOCH, timestampOf(organizationId));
        assertTrue(repository.isActive(organizationId));
    }

    @Test
    @DisplayName("Registering the same organization twice keeps a single row")
    void registerIfAbsent_calledTwice_keepsSingleRow() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        repository.registerIfAbsent(organizationId);

        // WHEN
        repository.registerIfAbsent(organizationId);

        // THEN
        assertEquals(1, jdbcTemplate.queryForObject(COUNT_SQL, Integer.class, organizationId));
    }

    @Test
    @DisplayName("A suspended organization is left untouched and stays inactive")
    void registerIfAbsent_existingSuspended_leavesRowUntouched() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        Instant suspendedAt = Instant.parse("2026-03-01T10:15:30Z");
        repository.apply(organizationId, "SUSPENDED", suspendedAt);

        // WHEN
        repository.registerIfAbsent(organizationId);

        // THEN
        assertEquals("SUSPENDED", statusOf(organizationId));
        assertEquals(suspendedAt, timestampOf(organizationId));
        assertFalse(repository.isActive(organizationId));
    }

    @Test
    @DisplayName("An active organization with a real timestamp keeps that timestamp")
    void registerIfAbsent_existingActiveWithRealTimestamp_keepsTimestamp() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        Instant activatedAt = Instant.parse("2026-02-01T08:00:00Z");
        repository.apply(organizationId, "ACTIVE", activatedAt);

        // WHEN
        repository.registerIfAbsent(organizationId);

        // THEN
        assertEquals(activatedAt, timestampOf(organizationId));
    }

    @Test
    @DisplayName("A delayed SUSPENDED fact from Users overrides an attested organization")
    void apply_delayedSuspendedAfterAttestation_overridesAttestedRow() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        repository.registerIfAbsent(organizationId);

        // WHEN
        repository.apply(organizationId, "SUSPENDED", Instant.parse("2020-01-01T00:00:00Z"));

        // THEN
        assertEquals("SUSPENDED", statusOf(organizationId));
        assertFalse(repository.isActive(organizationId));
    }

    @Test
    @DisplayName("A newer ACTIVE fact from Users replaces the epoch timestamp of an attested organization")
    void apply_newerActiveAfterAttestation_takesNewTimestamp() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        repository.registerIfAbsent(organizationId);
        Instant activatedAt = Instant.parse("2026-05-05T12:00:00Z");

        // WHEN
        repository.apply(organizationId, "ACTIVE", activatedAt);

        // THEN
        assertEquals(activatedAt, timestampOf(organizationId));
        assertTrue(repository.isActive(organizationId));
    }
}
