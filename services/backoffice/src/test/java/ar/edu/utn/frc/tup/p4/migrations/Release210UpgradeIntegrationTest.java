package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Smoke test only: reconstructs V56 with empty reporting, not a populated historical database. */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Migration smoke from V56 to latest with empty reporting on PostgreSQL")
class Release210UpgradeIntegrationTest {

    /** PostgreSQL version used by the local deployment. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Last migration present in v2.1.0. */
    private static final String PREVIOUS_VERSION = "56";

    /** A value that distinguishes existing application data from migration seed data. */
    private static final String EXISTING_DESCRIPTION = "Retained release upgrade data";

    @Test
    @DisplayName("Empty reporting upgrades to latest; one administration description survives")
    void migrate_emptyReporting_reachesLatestWithoutPendingMigrations() throws SQLException {
        // GIVEN reconstructed V56 with empty reporting and one changed administration description
        Flyway previous = flyway(PREVIOUS_VERSION);
        MigrateResult previousResult = previous.migrate();
        assertTrue(previousResult.success);
        assertEquals(PREVIOUS_VERSION, previousResult.targetSchemaVersion);

        try (Connection connection = openConnection();
             PreparedStatement update = connection.prepareStatement(
                     "UPDATE administration.global_parameter SET description = ? WHERE param_key = 'PAR-13'")) {
            update.setString(1, EXISTING_DESCRIPTION);
            assertEquals(1, update.executeUpdate());
        }

        // WHEN the same database is migrated with production's strict Flyway settings
        Flyway release = flyway("latest");
        String latest = Arrays.stream(release.info().all()).map(MigrationInfo::getVersion)
                .filter(Objects::nonNull).max(MigrationVersion::compareTo).orElseThrow().getVersion();
        MigrateResult releaseResult = release.migrate();

        // THEN all new migrations are applied without changing the existing row
        assertTrue(releaseResult.success);
        assertEquals(latest, releaseResult.targetSchemaVersion);
        assertEquals(0, release.info().pending().length);
        release.validate();
        try (Connection connection = openConnection();
             PreparedStatement description = connection.prepareStatement(
                     "SELECT description FROM administration.global_parameter WHERE param_key = 'PAR-13'");
             ResultSet row = description.executeQuery()) {
            assertTrue(row.next());
            assertEquals(EXISTING_DESCRIPTION, row.getString(1));
        }
    }

    private static Flyway flyway(String target) {
        return Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("administration", "reporting")
                .defaultSchema("administration")
                .locations("classpath:db/migration")
                .baselineOnMigrate(false)
                .outOfOrder(false)
                .target(target)
                .load();
    }

    private static Connection openConnection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
