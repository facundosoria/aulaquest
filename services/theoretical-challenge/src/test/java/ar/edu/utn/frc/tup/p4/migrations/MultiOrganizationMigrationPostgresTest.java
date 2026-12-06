package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU112 CA1 - The organization scope migration on an empty PostgreSQL database.
 *
 * <p>Needs Docker. Without Docker JUnit skips this class, so the migration is not verified in that run.</p>
 */
@EnabledIfDockerAvailable
class MultiOrganizationMigrationPostgresTest {

    private static final String EMPTY = "teoricos_hu112_empty";

    private static final List<String> ROOTS = List.of("items", "item_categories", "contents", "challenge_owner",
            "anonymization_run", "outbox_event", "processed_event", "course_cohort_state");

    private static final UUID EVENT = UUID.randomUUID();

    @BeforeAll
    static void migrateEmptyDatabase() throws SQLException {
        MigratedPostgres.start();
        try (Connection admin = MigratedPostgres.asOwner(); Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + EMPTY + " WITH (FORCE)");
            statement.execute("CREATE DATABASE " + EMPTY);
        }
        flyway().migrate();
    }

    @AfterAll
    static void dropDatabase() throws SQLException {
        try (Connection admin = MigratedPostgres.asOwner(); Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + EMPTY + " WITH (FORCE)");
        }
    }

    @Test
    @DisplayName("HU112 CA1: an empty database has required organization columns without defaults")
    void anEmptyDatabaseRequiresOrganizationWithoutDefaults() throws SQLException {
        try (Connection owner = owner()) {
            for (final String table : ROOTS) {
                assertEquals("NO", nullable(owner, table), table + " allows a null organization");
                assertNull(columnDefault(owner, table), table + " has an organization default");
            }
            assertTrue(exists(owner, "SELECT 1 FROM teoricos.sharing_scopes WHERE code = 'PLATFORM'"));
            assertThrows(SQLException.class, () -> insertCategoryWithoutOrganization(owner));
        }
    }

    @Test
    @DisplayName("HU112 CA7: the same event_id is accepted once per organization")
    void processedEventsAreKeyedByOrganization() throws SQLException {
        try (Connection owner = owner();
             PreparedStatement insert = owner.prepareStatement("INSERT INTO teoricos.processed_event "
                     + "(organization_id, event_id, event_type, processed_at) VALUES (?, ?, 'ATTEMPT_EXPIRED', now())")) {
            insert.setObject(1, TestOrganizations.PRIMARY);
            insert.setObject(2, EVENT);
            assertEquals(1, insert.executeUpdate());
            insert.setObject(1, TestOrganizations.OTHER);
            assertEquals(1, insert.executeUpdate(), "same event in another organization");
            insert.setObject(1, TestOrganizations.PRIMARY);
            assertThrows(SQLException.class, insert::executeUpdate, "same event twice in one organization");
        }
    }

    private static void insertCategoryWithoutOrganization(final Connection owner) throws SQLException {
        try (Statement statement = owner.createStatement()) {
            statement.execute("INSERT INTO teoricos.item_categories (author_id, name, created_at) "
                    + "VALUES ('migration-check', 'Missing organization', now())");
        }
    }

    private static Flyway flyway() {
        return Flyway.configure()
                .dataSource(url(), MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD)
                .schemas(MigratedPostgres.SCHEMA)
                .defaultSchema(MigratedPostgres.SCHEMA)
                .locations("classpath:db/migration")
                .placeholders(Map.of("app_user", MigratedPostgres.APP_USER,
                        "app_password", MigratedPostgres.APP_PASSWORD))
                .load();
    }

    private static String url() {
        return MigratedPostgres.url().replaceFirst("/" + MigratedPostgres.SCHEMA + "(\\?|$)", "/" + EMPTY + "$1");
    }

    private static Connection owner() throws SQLException {
        return DriverManager.getConnection(url(), MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD);
    }

    private static String nullable(final Connection connection, final String table) throws SQLException {
        return single(connection, "SELECT is_nullable FROM information_schema.columns WHERE table_schema = 'teoricos' "
                + "AND table_name = '" + table + "' AND column_name = 'organization_id'");
    }

    private static String columnDefault(final Connection connection, final String table) throws SQLException {
        return single(connection, "SELECT column_default FROM information_schema.columns WHERE table_schema = "
                + "'teoricos' AND table_name = '" + table + "' AND column_name = 'organization_id'");
    }

    private static boolean exists(final Connection connection, final String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet row = statement.executeQuery(sql)) {
            return row.next();
        }
    }

    private static String single(final Connection connection, final String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet row = statement.executeQuery(sql)) {
            assertTrue(row.next(), sql);
            return row.getString(1);
        }
    }
}
