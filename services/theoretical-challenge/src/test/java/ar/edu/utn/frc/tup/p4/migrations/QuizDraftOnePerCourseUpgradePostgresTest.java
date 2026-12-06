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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Un borrador por profesor y por curso: la migracion da de baja los borradores vivos sin curso (de la version de un
 * borrador por profesor) y conserva el que lo tiene, que pasa a ser el de ese curso. Despues la base no admite dos
 * borradores vivos del mismo curso, admite uno por cada curso y no admite uno vivo sin curso.
 *
 * <p>Parte de una base en la version anterior, como la dejo el borrador por profesor que ya esta desplegado, y
 * migra encima sin reescribir ninguna migracion aplicada. <strong>Necesita Docker.</strong></p>
 */
@EnabledIfDockerAvailable
class QuizDraftOnePerCourseUpgradePostgresTest {

    private static final MigrationVersion ONE_PER_COURSE = MigrationVersion.fromVersion("20261103160000");
    private static final String DATABASE = "teoricos_upgrade_quiz_draft_course";
    private static final String TEACHER_WITH_COURSE = "prof-con-curso";
    private static final String TEACHER_WITHOUT_COURSE = "prof-sin-curso";
    private static final String TEMPORARY_TEACHER = "prof-temporal-por-curso";

    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID OTHER_COURSE = UUID.randomUUID();
    private static final UUID WITH_COURSE = UUID.randomUUID();
    private static final UUID WITHOUT_COURSE = UUID.randomUUID();

    private static String url;

    @BeforeAll
    static void aDatabaseWithTheOneDraftPerProfessorSchemaIsUpgraded() throws SQLException {
        MigratedPostgres.start();
        url = MigratedPostgres.url().replaceFirst("/" + MigratedPostgres.SCHEMA + "(\\?|$)", "/" + DATABASE + "$1");
        try (Connection admin = MigratedPostgres.asOwner();
             Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE);
            statement.execute("CREATE DATABASE " + DATABASE);
        }
        flyway(versionBefore()).migrate();
        try (Connection owner = ownerConnection()) {
            insertDraft(owner, WITH_COURSE, TEACHER_WITH_COURSE, COURSE, false);
            insertDraft(owner, WITHOUT_COURSE, TEACHER_WITHOUT_COURSE, null, false);
        }
        flyway(null).migrate();
    }

    @AfterAll
    static void dropTheUpgradedDatabase() throws SQLException {
        try (Connection admin = MigratedPostgres.asOwner();
             Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE + " WITH (FORCE)");
        }
    }

    @Test
    @DisplayName("el borrador sin curso se da de baja y el que tiene curso queda vivo")
    void theDraftWithoutACourseIsDeletedAndTheOneWithACourseStays() throws SQLException {
        assertEquals(List.of(WITH_COURSE.toString()), liveDrafts());
    }

    @Test
    @DisplayName("la base rechaza dos borradores vivos del mismo curso y admite uno por cada curso y otro tras la baja")
    void theDatabaseAllowsOneLiveDraftPerProfessorAndCourse() throws SQLException {
        final UUID first = UUID.randomUUID();
        try (Connection owner = ownerConnection(); Statement statement = owner.createStatement()) {
            insertDraft(owner, first, TEMPORARY_TEACHER, COURSE, false);
            assertThrows(SQLException.class,
                    () -> insertDraft(owner, UUID.randomUUID(), TEMPORARY_TEACHER, COURSE, false));
            insertDraft(owner, UUID.randomUUID(), TEMPORARY_TEACHER, OTHER_COURSE, false);

            statement.executeUpdate("UPDATE teoricos.quiz_draft SET deleted_at = now() WHERE id = '" + first + "'");
            insertDraft(owner, UUID.randomUUID(), TEMPORARY_TEACHER, COURSE, false);
        } finally {
            deleteTemporaryDrafts();
        }
    }

    @Test
    @DisplayName("un borrador vivo sin curso no entra por el CHECK, y uno dado de baja si")
    void aLiveDraftWithoutACourseIsRejected() throws SQLException {
        try (Connection owner = ownerConnection()) {
            assertThrows(SQLException.class,
                    () -> insertDraft(owner, UUID.randomUUID(), TEMPORARY_TEACHER, null, false));
            insertDraft(owner, UUID.randomUUID(), TEMPORARY_TEACHER, null, true);
        } finally {
            deleteTemporaryDrafts();
        }
    }

    // Para no alterar lo que mira el otro test, sea cual sea el orden.
    private static void deleteTemporaryDrafts() throws SQLException {
        try (Connection owner = ownerConnection(); Statement statement = owner.createStatement()) {
            statement.executeUpdate("DELETE FROM teoricos.quiz_draft WHERE professor_id = '" + TEMPORARY_TEACHER + "'");
        }
    }

    private static List<String> liveDrafts() throws SQLException {
        final List<String> live = new ArrayList<>();
        try (Connection owner = ownerConnection();
             Statement statement = owner.createStatement();
             ResultSet rows = statement.executeQuery("SELECT id FROM teoricos.quiz_draft WHERE deleted_at IS NULL "
                     + "AND professor_id <> '" + TEMPORARY_TEACHER + "' ORDER BY id::text")) {
            while (rows.next()) {
                live.add(rows.getString(1));
            }
        }
        return live;
    }

    // Las columnas de quiz_draft hasta la migracion anterior; el CHECK de la nueva solo existe despues de migrar.
    private static void insertDraft(final Connection connection, final UUID id, final String professor,
                                    final UUID course, final boolean deleted) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO teoricos.quiz_draft "
                + "(id, organization_id, professor_id, course_cohort_id, content, created_at, updated_at, deleted_at, "
                + "version) VALUES (?, ?, ?, ?, '{}'::jsonb, now(), now(), "
                + (deleted ? "now()" : "NULL") + ", 0)")) {
            insert.setObject(1, id);
            insert.setObject(2, TestOrganizations.PRIMARY);
            insert.setString(3, professor);
            insert.setObject(4, course);
            insert.executeUpdate();
        }
    }

    /** La migracion anterior a la de un borrador por curso, buscada y no escrita a mano. */
    private static String versionBefore() {
        return Arrays.stream(flyway(null).info().all())
                .map(MigrationInfo::getVersion)
                .filter(candidate -> candidate != null && candidate.compareTo(ONE_PER_COURSE) < 0)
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
