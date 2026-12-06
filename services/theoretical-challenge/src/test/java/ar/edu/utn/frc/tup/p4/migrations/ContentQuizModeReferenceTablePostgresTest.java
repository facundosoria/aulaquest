package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;

import ar.edu.utn.frc.tup.p4.models.QuizMode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU78 (#7228) - El modo del cuestionario en la base: {@code teoricos.quiz_modes} tiene
 * exactamente los valores de {@link QuizMode}, y la foreign key de {@code contents.quiz_mode}
 * rechaza cualquier otro aunque la aplicacion lo deje pasar.
 *
 * <p><strong>Necesita Docker.</strong> Corre las migraciones reales sobre PostgreSQL y
 * escribe con el usuario de aplicacion, como produccion. Sin Docker JUnit lo saltea,
 * y saltado quiere decir que la restriccion no se verifico en esa corrida.</p>
 */
@EnabledIfDockerAvailable
class ContentQuizModeReferenceTablePostgresTest {

    /** foreign_key_violation. Se compara el codigo y no el texto, que cambia con el idioma del servidor. */
    private static final String FOREIGN_KEY_VIOLATION = "23503";

    /** not_null_violation. */
    private static final String NOT_NULL_VIOLATION = "23502";

    private static final String INSERT_WITH_MODE = "INSERT INTO teoricos.contents "
            + "(organization_id, id, author_id, total_points, correction, created_at, quiz_mode) "
            + "VALUES ('" + TestOrganizations.PRIMARY + "', ?, 'prof-quiz-mode-78', 100.00, 'IMMEDIATE', now(), ?)";

    private final UUID content = UUID.randomUUID();

    @BeforeAll
    static void migrate() {
        MigratedPostgres.start();
    }

    @AfterEach
    void cleanUp() throws SQLException {
        // El usuario de aplicacion no puede borrar (HU20): limpia el dueno.
        try (Connection owner = MigratedPostgres.asOwner();
             PreparedStatement delete = owner.prepareStatement("DELETE FROM teoricos.contents WHERE id = ?")) {
            delete.setObject(1, content);
            delete.executeUpdate();
        }
    }

    /**
     * Compara contra el enum y no contra una lista escrita a mano: si alguien suma un modo
     * a {@link QuizMode} y se olvida del {@code INSERT}, falla aca y no en produccion.
     */
    @Test
    @DisplayName("HU78 #7228: quiz_modes tiene exactamente los valores de QuizMode")
    void quizModesHasExactlyTheValuesOfQuizMode() throws SQLException {
        final Set<String> expected = Arrays.stream(QuizMode.values())
                .map(Enum::name)
                .collect(Collectors.toSet());

        final Set<String> found = new HashSet<>();
        try (Connection app = MigratedPostgres.asAppUser();
             Statement statement = app.createStatement();
             ResultSet rows = statement.executeQuery("SELECT code FROM teoricos.quiz_modes")) {
            while (rows.next()) {
                found.add(rows.getString(1));
            }
        }
        assertEquals(expected, found);
    }

    /**
     * @param mode un modo que no esta en la tabla de referencia
     */
    @ParameterizedTest(name = "quiz_mode {0}")
    @ValueSource(strings = {"MAGO", "wizard", "STANDARD ", ""})
    @DisplayName("HU78 #7228: la base rechaza un modo que no esta en quiz_modes")
    void theDatabaseRejectsAModeOutsideQuizModes(final String mode) throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement insert = app.prepareStatement(INSERT_WITH_MODE)) {
            insert.setObject(1, content);
            insert.setString(2, mode);

            final SQLException rejected = assertThrows(SQLException.class, insert::executeUpdate);

            assertEquals(FOREIGN_KEY_VIOLATION, rejected.getSQLState(), rejected.getMessage());
            assertTrue(rejected.getMessage().contains("fk_contents_quiz_mode"), rejected.getMessage());
        }
    }

    /** NOT NULL: un contenido nunca queda sin modo; el valor por defecto es STANDARD, no null. */
    @Test
    @DisplayName("HU78 #7228: la base rechaza un contenido con modo nulo")
    void theDatabaseRejectsANullMode() throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement insert = app.prepareStatement(INSERT_WITH_MODE)) {
            insert.setObject(1, content);
            insert.setNull(2, Types.VARCHAR);

            final SQLException rejected = assertThrows(SQLException.class, insert::executeUpdate);

            assertEquals(NOT_NULL_VIOLATION, rejected.getSQLState());
        }
    }

    /**
     * @param mode cada modo de {@link QuizMode}
     */
    @ParameterizedTest(name = "quiz_mode {0}")
    @EnumSource(QuizMode.class)
    @DisplayName("HU78 #7228: la base acepta cada modo de QuizMode")
    void theDatabaseAcceptsEveryQuizMode(final QuizMode mode) throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement insert = app.prepareStatement(INSERT_WITH_MODE)) {
            insert.setObject(1, content);
            insert.setString(2, mode.name());
            assertEquals(1, insert.executeUpdate());
        }
        assertEquals(mode.name(), storedMode());
    }

    /** Una composicion que no envia el modo queda como cuestionario comun. */
    @Test
    @DisplayName("HU78 #7228: un contenido sin modo queda STANDARD")
    void aContentWithoutModeIsStandard() throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement insert = app.prepareStatement("INSERT INTO teoricos.contents "
                     + "(organization_id, id, author_id, total_points, correction, created_at) "
                     + "VALUES ('" + TestOrganizations.PRIMARY + "', ?, 'prof-quiz-mode-78', 100.00, 'IMMEDIATE', now())")) {
            insert.setObject(1, content);
            assertEquals(1, insert.executeUpdate());
        }
        assertEquals(QuizMode.STANDARD.name(), storedMode());
    }

    private String storedMode() throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement select = app.prepareStatement(
                     "SELECT quiz_mode FROM teoricos.contents WHERE id = ?")) {
            select.setObject(1, content);
            try (ResultSet row = select.executeQuery()) {
                assertTrue(row.next(), "no se guardo el contenido " + content);
                return row.getString(1);
            }
        }
    }
}
