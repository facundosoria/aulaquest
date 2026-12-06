package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;

import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU82 (#7973) - El plazo de correccion manual en la base: el estado {@code EXPIRED} entra en
 * la tabla de referencia, la evaluacion guarda su vencimiento y el aviso del motor, y el plazo
 * que manda el motor al abrir el intento queda acotado.
 *
 * <p><strong>Necesita Docker.</strong> Corre las migraciones reales sobre PostgreSQL y escribe
 * con el usuario de aplicacion, como produccion. Sin Docker JUnit lo saltea, y saltado quiere
 * decir que las restricciones no se verificaron en esa corrida.</p>
 */
@EnabledIfDockerAvailable
class ManualCorrectionDeadlinePostgresTest {

    /** check_violation. Se compara el codigo y no el texto, que cambia con el idioma del servidor. */
    private static final String CHECK_VIOLATION = "23514";

    private final UUID content = UUID.randomUUID();
    private final UUID draft = UUID.randomUUID();
    private final UUID evaluation = UUID.randomUUID();

    @BeforeAll
    static void migrate() {
        MigratedPostgres.start();
    }

    @BeforeEach
    void aContent() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             PreparedStatement insert = owner.prepareStatement("INSERT INTO teoricos.contents "
                     + "(organization_id, id, author_id, total_points, correction, created_at) "
                     + "VALUES ('" + TestOrganizations.PRIMARY + "', ?, 'prof-hu82', 100.00, 'DEFERRED', now())")) {
            insert.setObject(1, content);
            insert.executeUpdate();
        }
    }

    @AfterEach
    void cleanUp() throws SQLException {
        // El usuario de aplicacion no puede borrar (HU20): limpia el dueno.
        try (Connection owner = MigratedPostgres.asOwner()) {
            for (final String table : new String[] {"evaluation", "draft_attempt"}) {
                try (PreparedStatement delete = owner.prepareStatement(
                        "DELETE FROM teoricos." + table + " WHERE content_id = ?")) {
                    delete.setObject(1, content);
                    delete.executeUpdate();
                }
            }
            try (PreparedStatement delete = owner.prepareStatement("DELETE FROM teoricos.contents WHERE id = ?")) {
                delete.setObject(1, content);
                delete.executeUpdate();
            }
        }
    }

    @Test
    @DisplayName("HU82 #7973: una evaluacion vencida guarda EXPIRED, su vencimiento y el aviso del motor")
    void anExpiredEvaluationKeepsItsDeadlineAndTheEngineNotice() throws SQLException {
        final Instant due = Instant.parse("2026-10-13T12:00:00Z");
        final Instant notice = Instant.parse("2026-10-13T12:05:00Z");
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement insert = app.prepareStatement("INSERT INTO teoricos.evaluation "
                     + "(id, delivery_id, content_id, status, correction, created_at, closed_at, "
                     + "correction_due_at, engine_expired_at) VALUES (?, ?, ?, ?, 'DEFERRED', now(), now(), ?, ?)")) {
            insert.setObject(1, evaluation);
            insert.setObject(2, UUID.randomUUID());
            insert.setObject(3, content);
            insert.setString(4, EvaluationStatus.EXPIRED);
            insert.setTimestamp(5, Timestamp.from(due));
            insert.setTimestamp(6, Timestamp.from(notice));
            assertEquals(1, insert.executeUpdate());
        }

        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement select = app.prepareStatement("SELECT status, correction_due_at, engine_expired_at "
                     + "FROM teoricos.evaluation WHERE id = ?")) {
            select.setObject(1, evaluation);
            try (ResultSet row = select.executeQuery()) {
                assertTrue(row.next());
                assertEquals(EvaluationStatus.EXPIRED, row.getString(1));
                assertEquals(due, row.getTimestamp(2).toInstant());
                assertEquals(notice, row.getTimestamp(3).toInstant());
            }
        }
    }

    /**
     * @param hours un plazo fuera del rango que acepta la apertura
     */
    @ParameterizedTest(name = "correction_deadline_hours {0}")
    @ValueSource(ints = {0, -1, 721})
    @DisplayName("HU82 #7975: la base rechaza un plazo de correccion fuera de 1 a 720 horas")
    void theDatabaseRejectsADeadlineOutOfRange(final int hours) throws SQLException {
        final SQLException rejected = assertThrows(SQLException.class, () -> insertDraft(hours));

        assertEquals(CHECK_VIOLATION, rejected.getSQLState(), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("ck_draft_attempt_correction_deadline_hours"), rejected.getMessage());
    }

    /**
     * @param hours un plazo dentro del rango, o {@code null} si el motor no mando ninguno
     */
    @ParameterizedTest(name = "correction_deadline_hours {0}")
    @ValueSource(ints = {1, 72, 720})
    @DisplayName("HU82 #7975: la base acepta un plazo de correccion de 1 a 720 horas")
    void theDatabaseAcceptsADeadlineInRange(final int hours) throws SQLException {
        assertEquals(1, insertDraft(hours));
    }

    @Test
    @DisplayName("HU82 #7975: un intento abierto sin plazo del motor queda con el plazo nulo")
    void anAttemptWithoutDeadlineKeepsItNull() throws SQLException {
        assertEquals(1, insertDraft(null));
    }

    private int insertDraft(final Integer hours) throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement insert = app.prepareStatement("INSERT INTO teoricos.draft_attempt "
                     + "(id, delivery_id, content_id, student_id, closed, created_at, updated_at, "
                     + "correction_deadline_hours) VALUES (?, ?, ?, '7', false, now(), now(), ?)")) {
            insert.setObject(1, draft);
            insert.setObject(2, UUID.randomUUID());
            insert.setObject(3, content);
            if (hours == null) {
                insert.setNull(4, Types.INTEGER);
            } else {
                insert.setInt(4, hours);
            }
            return insert.executeUpdate();
        }
    }
}
