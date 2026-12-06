package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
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
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F-01: la migracion de propiedad del contenido backfillea las filas legacy como {@code TEACHER}/autor sin
 * cambiar la cohorte que ya tenian.
 *
 * <p>Reproduce la actualizacion real: se migra una base hasta la version anterior a F-01, se guardan contenidos
 * con el esquema viejo y despues se aplica la migracion encima. Un esquema nuevo probaria solo los DEFAULT, no
 * lo que ya existe en produccion.</p>
 *
 * <p><strong>Necesita Docker.</strong> Sin Docker JUnit saltea la clase y el backfill no se verifico.</p>
 */
@EnabledIfDockerAvailable
class ContentCohortOwnershipMigrationPostgresTest {

    /**
     * La ultima migracion que develop ya tiene aplicada en las bases reales. F-01 tiene que ser estrictamente
     * posterior: con {@code out-of-order=false} (application-prod.properties) una migracion anterior a esta
     * hace fallar el arranque con "Detected resolved migration not applied".
     */
    private static final MigrationVersion BEFORE_F01 = MigrationVersion.fromVersion("20261122140000");

    private static final String DATABASE = "teoricos_ownership_f01";

    private static final UUID AUTHOR = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COHORT = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private static final UUID PERSONAL = UUID.randomUUID();
    private static final UUID WITH_COHORT = UUID.randomUUID();
    private static final UUID LEGACY_AUTHOR = UUID.randomUUID();
    private static final UUID DELETED = UUID.randomUUID();

    private static String url;

    @BeforeAll
    static void anOldDatabaseIsUpgraded() throws SQLException {
        MigratedPostgres.start();
        url = MigratedPostgres.url().replaceFirst("/" + MigratedPostgres.SCHEMA + "(\\?|$)", "/" + DATABASE + "$1");
        try (Connection admin = MigratedPostgres.asOwner();
             Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE);
            statement.execute("CREATE DATABASE " + DATABASE);
        }

        flyway(BEFORE_F01).migrate();
        try (Connection owner = owner()) {
            insertOldContent(owner, PERSONAL, AUTHOR.toString(), null, null);
            insertOldContent(owner, WITH_COHORT, AUTHOR.toString(), COHORT, null);
            insertOldContent(owner, LEGACY_AUTHOR, "prof-legacy", null, null);
            insertOldContent(owner, DELETED, AUTHOR.toString(), null, Instant.now());
        }

        flyway(null).migrate();
    }

    @Test
    @DisplayName("F-01: una base ya en la ultima migracion de develop se actualiza sin pedir out-of-order")
    void anUpToDateDatabaseValidatesAndNeedsNoOutOfOrder() {
        final var flyway = flyway(null);
        flyway.validate();
        assertTrue(flyway.info().pending().length == 0, "quedo una migracion sin aplicar");
        assertEquals("20261123120000", flyway.info().current().getVersion().getVersion());
    }

    @AfterAll
    static void dropTheUpgradedDatabase() throws SQLException {
        try (Connection admin = MigratedPostgres.asOwner();
             Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE + " WITH (FORCE)");
        }
    }

    @Test
    @DisplayName("F-01: las filas legacy quedan TEACHER/autor y conservan su cohorte")
    void legacyRowsAreBackfilledAsTeacherWithoutTouchingTheirCohort() throws SQLException {
        try (Connection owner = owner()) {
            assertOwnership(owner, PERSONAL, AUTHOR, null);
            assertOwnership(owner, WITH_COHORT, AUTHOR, COHORT);
            assertOwnership(owner, DELETED, AUTHOR, null);

            try (PreparedStatement select = owner.prepareStatement(
                    "SELECT owner_type, owner_id, course_cohort_id FROM teoricos.contents WHERE id = ?")) {
                select.setObject(1, LEGACY_AUTHOR);
                try (ResultSet row = select.executeQuery()) {
                    assertTrue(row.next(), "se perdio el contenido legacy");
                    assertEquals("TEACHER", row.getString(1));
                    assertNull(row.getObject(2), "un autor que no es UUID no inventa owner_id");
                    assertNull(row.getObject(3));
                }
            }
        }
    }

    @Test
    @DisplayName("F-01: la columna de la cohorte destino de la copia existe")
    void copyRowsCarryAnOptionalDestinationCohort() throws SQLException {
        try (Connection owner = owner();
             PreparedStatement select = owner.prepareStatement(
                     "SELECT destination_course_cohort_id FROM teoricos.content_copies LIMIT 0")) {
            select.executeQuery().close();
        }
    }

    private static void assertOwnership(final Connection owner, final UUID content, final UUID expectedOwner,
                                        final UUID expectedCohort) throws SQLException {
        try (PreparedStatement select = owner.prepareStatement("SELECT owner_type, owner_id, created_by, "
                + "last_edited_by, course_cohort_id FROM teoricos.contents WHERE id = ?")) {
            select.setObject(1, content);
            try (ResultSet row = select.executeQuery()) {
                assertTrue(row.next(), "se perdio el contenido " + content);
                assertEquals("TEACHER", row.getString(1), "owner_type de " + content);
                assertEquals(expectedOwner, row.getObject(2), "owner_id de " + content);
                assertEquals(expectedOwner, row.getObject(3), "created_by de " + content);
                assertEquals(expectedOwner, row.getObject(4), "last_edited_by de " + content);
                assertEquals(expectedCohort, row.getObject(5), "cohorte de " + content);
            }
        }
    }

    private static void insertOldContent(final Connection connection, final UUID id, final String author,
                                         final UUID cohort, final Instant deletedAt) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO teoricos.contents "
                + "(id, author_id, total_points, correction, created_at, course_cohort_id, deleted_at, "
                + "organization_id) VALUES (?, ?, 100.00, 'IMMEDIATE', ?, ?, ?, ?)")) {
            insert.setObject(1, id);
            insert.setString(2, author);
            insert.setTimestamp(3, Timestamp.from(Instant.now()));
            insert.setObject(4, cohort);
            insert.setTimestamp(5, deletedAt == null ? null : Timestamp.from(deletedAt));
            insert.setObject(6, TestOrganizations.PRIMARY);
            insert.executeUpdate();
        }
    }

    private static Connection owner() throws SQLException {
        return DriverManager.getConnection(url, MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD);
    }

    private static Flyway flyway(final MigrationVersion target) {
        final var configuration = Flyway.configure()
                .dataSource(url, MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD)
                .schemas(MigratedPostgres.SCHEMA)
                .defaultSchema(MigratedPostgres.SCHEMA)
                .locations("classpath:db/migration")
                .placeholders(Map.of("app_user", MigratedPostgres.APP_USER,
                        "app_password", MigratedPostgres.APP_PASSWORD));
        if (target != null) {
            configuration.target(target);
        }
        return configuration.load();
    }
}
