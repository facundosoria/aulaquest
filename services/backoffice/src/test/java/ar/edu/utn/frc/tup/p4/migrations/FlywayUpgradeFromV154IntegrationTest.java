package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.flywaydb.core.api.output.ValidateResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Upgrades a database already at V154, the last version of develop before the
 * ingestion monitor, with the same strict Flyway settings as production
 * (out-of-order off): V155 must apply on top of it and validate afterwards.
 * The upgrade stops at V155, so migrations added after it do not change what
 * this test proves. FlywayMigrationsIntegrationTest covers the empty database.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Integration test of the upgrade from V154 to V155 on PostgreSQL")
class FlywayUpgradeFromV154IntegrationTest {

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private static Flyway flyway(String target) {
        return Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("administration", "reporting")
                .defaultSchema("administration")
                .locations("classpath:db/migration")
                .outOfOrder(false)
                .target(target)
                .load();
    }

    @Test
    @DisplayName("A database at V154 takes V155 only, and the result validates with out-of-order off")
    void migrate_fromV154_appliesOnlyV155AndValidates() throws SQLException {
        // GIVEN
        MigrateResult base = flyway("154").migrate();
        assertTrue(base.success);
        assertEquals("154", base.targetSchemaVersion);

        // WHEN
        MigrateResult upgrade = flyway("155").migrate();

        // THEN
        assertTrue(upgrade.success);
        assertEquals(1, upgrade.migrationsExecuted);
        assertEquals("154", upgrade.initialSchemaVersion);
        assertEquals("155", upgrade.targetSchemaVersion);
        ValidateResult validation = flyway("155").validateWithResult();
        assertTrue(validation.validationSuccessful, validation.getAllErrorMessages());
        try (Connection connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword());
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT is_nullable FROM information_schema.columns "
                     + "WHERE table_schema = 'reporting' AND table_name = 'ingestion_failure' "
                     + "AND column_name = 'organization_id'")) {
            assertTrue(resultSet.next(), "V155 must add reporting.ingestion_failure.organization_id");
            assertEquals("YES", resultSet.getString("is_nullable"));
        }
    }
}
