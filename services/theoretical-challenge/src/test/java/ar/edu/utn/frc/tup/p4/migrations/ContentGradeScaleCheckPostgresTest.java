package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU71 - CA2 en la ultima barrera: {@code ck_contents_grade_scale} rechaza cualquier escala
 * distinta de 10 y de 100 aunque la aplicacion la deje pasar.
 *
 * <p><strong>Necesita Docker.</strong> Corre las migraciones reales sobre PostgreSQL y
 * escribe con el usuario de aplicacion, como produccion. Sin Docker JUnit lo saltea,
 * y saltado quiere decir que la restriccion no se verifico en esa corrida.</p>
 */
@EnabledIfDockerAvailable
class ContentGradeScaleCheckPostgresTest {

    /** check_violation. Se compara el codigo y no el texto, que cambia con el idioma del servidor. */
    private static final String CHECK_VIOLATION = "23514";

    /** not_null_violation. */
    private static final String NOT_NULL_VIOLATION = "23502";

    private static final String INSERT = "INSERT INTO teoricos.contents "
            + "(organization_id, id, author_id, total_points, correction, created_at, grade_scale) "
            + "VALUES ('" + TestOrganizations.PRIMARY + "', ?, 'prof-check-71', 100.00, 'IMMEDIATE', now(), ?)";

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
     * @param scale una escala que la restriccion tiene que rechazar
     */
    @ParameterizedTest(name = "grade_scale {0}")
    @ValueSource(ints = {0, 1, 9, 11, 50, 99, 101, 1000, -10})
    void theDatabaseRejectsAScaleOtherThanTenOrAHundred(final int scale) throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement insert = app.prepareStatement(INSERT)) {
            insert.setObject(1, content);
            insert.setInt(2, scale);

            SQLException rejected = assertThrows(SQLException.class, insert::executeUpdate);

            assertEquals(CHECK_VIOLATION, rejected.getSQLState());
            assertTrue(rejected.getMessage().contains("ck_contents_grade_scale"), rejected.getMessage());
        }
    }

    /** NOT NULL: nunca se guarda un contenido sin escala; el valor por defecto es 100, no null. */
    @Test
    void theDatabaseRejectsANullScale() throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement insert = app.prepareStatement(INSERT)) {
            insert.setObject(1, content);
            insert.setNull(2, java.sql.Types.INTEGER);

            SQLException rejected = assertThrows(SQLException.class, insert::executeUpdate);

            assertEquals(NOT_NULL_VIOLATION, rejected.getSQLState());
        }
    }

    /**
     * @param scale una de las dos escalas que acepta la restriccion
     */
    @ParameterizedTest(name = "grade_scale {0}")
    @ValueSource(ints = {10, 100})
    void theDatabaseAcceptsTenAndAHundred(final int scale) throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement insert = app.prepareStatement(INSERT)) {
            insert.setObject(1, content);
            insert.setInt(2, scale);
            assertEquals(1, insert.executeUpdate());
        }
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement select = app.prepareStatement(
                     "SELECT grade_scale FROM teoricos.contents WHERE id = ?")) {
            select.setObject(1, content);
            try (ResultSet row = select.executeQuery()) {
                assertTrue(row.next());
                assertEquals(scale, row.getInt(1));
            }
        }
    }
}
