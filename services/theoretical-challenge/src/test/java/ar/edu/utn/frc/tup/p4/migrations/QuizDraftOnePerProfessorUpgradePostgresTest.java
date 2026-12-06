package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Un borrador por profesor: la migracion deja vivo solo el mas reciente de cada profesor y despues la base no
 * admite un segundo borrador vivo, pero si uno nuevo cuando el anterior se dio de baja.
 *
 * <p>Parte de una base en la version anterior con varios borradores por profesor, como los que dejo la primera
 * version del servicio. <strong>Necesita Docker.</strong></p>
 */
@EnabledIfDockerAvailable
class QuizDraftOnePerProfessorUpgradePostgresTest {

    private static final MigrationVersion ONE_PER_PROFESSOR = MigrationVersion.fromVersion("20261103100000");
    private static final String DATABASE = "teoricos_upgrade_quiz_draft";
    private static final String TEACHER = "prof-con-varios-borradores";
    private static final String OTHER_TEACHER = "prof-con-un-borrador";
    private static final String TEMPORARY_TEACHER = "prof-temporal";

    private static final UUID OLDEST = UUID.randomUUID();
    private static final UUID MIDDLE = UUID.randomUUID();
    private static final UUID NEWEST = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();

    private static String url;

    @BeforeAll
    static void aDatabaseWithSeveralDraftsPerProfessorIsUpgraded() throws SQLException {
        MigratedPostgres.start();
        url = MigratedPostgres.url().replaceFirst("/" + MigratedPostgres.SCHEMA + "(\\?|$)", "/" + DATABASE + "$1");
        try (Connection admin = MigratedPostgres.asOwner();
             Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE);
            statement.execute("CREATE DATABASE " + DATABASE);
        }
        flyway(versionBefore()).migrate();
        try (Connection owner = ownerConnection()) {
            insertOldDraft(owner, OLDEST, TEACHER, "2026-10-01T10:00:00Z");
            insertOldDraft(owner, NEWEST, TEACHER, "2026-10-03T10:00:00Z");
            insertOldDraft(owner, MIDDLE, TEACHER, "2026-10-02T10:00:00Z");
            insertOldDraft(owner, OTHER, OTHER_TEACHER, "2026-10-01T10:00:00Z");
        }
        // Solo hasta su migracion: las posteriores (un borrador por curso) cambian lo que este test mira.
        flyway(ONE_PER_PROFESSOR.getVersion()).migrate();
    }

    @AfterAll
    static void dropTheUpgradedDatabase() throws SQLException {
        try (Connection admin = MigratedPostgres.asOwner();
             Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE + " WITH (FORCE)");
        }
    }

    @Test
    @DisplayName("queda vivo solo el borrador mas reciente de cada profesor y los demas se dan de baja")
    void onlyTheNewestDraftOfEachProfessorStaysAlive() throws SQLException {
        assertEquals(Stream.of(NEWEST, OTHER).map(UUID::toString).sorted().toList(), liveDrafts());
    }

    @Test
    @DisplayName("la base rechaza un segundo borrador vivo del profesor y acepta uno nuevo tras la baja")
    void theDatabaseAllowsOneLiveDraftPerProfessor() throws SQLException {
        final UUID first = UUID.randomUUID();
        try (Connection owner = ownerConnection(); Statement statement = owner.createStatement()) {
            insertDraft(owner, first, TEMPORARY_TEACHER);
            assertThrows(SQLException.class, () -> insertDraft(owner, UUID.randomUUID(), TEMPORARY_TEACHER));

            statement.executeUpdate("UPDATE teoricos.quiz_draft SET deleted_at = now() WHERE id = '" + first + "'");
            insertDraft(owner, UUID.randomUUID(), TEMPORARY_TEACHER);
        } finally {
            // Para no alterar lo que mira el otro test, sea cual sea el orden.
            try (Connection owner = ownerConnection(); Statement statement = owner.createStatement()) {
                statement.executeUpdate("DELETE FROM teoricos.quiz_draft WHERE professor_id = '" + TEMPORARY_TEACHER + "'");
            }
        }
    }

    private static List<String> liveDrafts() throws SQLException {
        final List<String> live = new ArrayList<>();
        try (Connection owner = ownerConnection();
             Statement statement = owner.createStatement();
             ResultSet rows = statement.executeQuery("SELECT id FROM teoricos.quiz_draft WHERE deleted_at IS NULL "
                     + "ORDER BY id::text")) {
            while (rows.next()) {
                live.add(rows.getString(1));
            }
        }
        return live;
    }

    // Las columnas de quiz_draft antes de la migracion: el insert de la version anterior del servicio.
    private static void insertOldDraft(final Connection connection, final UUID id, final String professor,
                                       final String updatedAt) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO teoricos.quiz_draft "
                + "(id, organization_id, professor_id, content, created_at, updated_at, version) "
                + "VALUES (?, ?, ?, '{}'::jsonb, ?::timestamptz, ?::timestamptz, 0)")) {
            insert.setObject(1, id);
            insert.setObject(2, TestOrganizations.PRIMARY);
            insert.setString(3, professor);
            insert.setString(4, updatedAt);
            insert.setString(5, updatedAt);
            insert.executeUpdate();
        }
    }

    private static void insertDraft(final Connection connection, final UUID id, final String professor)
            throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO teoricos.quiz_draft "
                + "(id, organization_id, professor_id, course_cohort_id, content, created_at, updated_at, version) "
                + "VALUES (?, ?, ?, NULL, '{}'::jsonb, now(), now(), 0)")) {
            insert.setObject(1, id);
            insert.setObject(2, TestOrganizations.PRIMARY);
            insert.setString(3, professor);
            insert.executeUpdate();
        }
    }

    /** La migracion anterior a la de un borrador por profesor, buscada y no escrita a mano. */
    private static String versionBefore() {
        return Arrays.stream(flyway(null).info().all())
                .map(MigrationInfo::getVersion)
                .filter(candidate -> candidate != null && candidate.compareTo(ONE_PER_PROFESSOR) < 0)
                .max(Comparator.naturalOrder())
                .orElseThrow()
                .getVersion();
    }

    private static Flyway flyway(final String target) {
        final var config = Flyway.configure()
                .dataSource(url, MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD)
                .schemas(MigratedPostgres.SCHEMA)
                .defaultSchema(MigratedPostgres.SCHEMA)
                .locations("classpath:db/migration")
                .placeholders(Map.of("app_user", MigratedPostgres.APP_USER,
                        "app_password", MigratedPostgres.APP_PASSWORD));
        return (target == null ? config : config.target(target)).load();
    }

    private static Connection ownerConnection() throws SQLException {
        return DriverManager.getConnection(url, MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD);
    }
}
