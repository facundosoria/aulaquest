package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * HU19 / D12 - La migracion de {@code anonymization_run} contra PostgreSQL: que los CHECK rechacen
 * conteos imposibles y un plazo invalido, que la tabla no tenga ninguna columna para un id de alumno,
 * que existan los indices, y que el usuario de la aplicacion no pueda borrar el registro (HU20).
 *
 * <p><strong>Necesita Docker</strong>, como {@link ApplicationUserPermissionsTest}: H2 no aplica los
 * permisos de la V2 ni corre esta migracion (el esquema de los tests lo genera Hibernate).</p>
 */
@EnabledIfDockerAvailable
class AnonymizationRunMigrationPostgresTest {

    /** check_violation. Se afirma el codigo y no el texto, que cambia con el idioma del servidor. */
    private static final String CHECK_VIOLATION = "23514";

    /** insufficient_privilege: el REVOKE de HU20. */
    private static final String INSUFFICIENT_PRIVILEGE = "42501";

    private static final String INSERT = "INSERT INTO teoricos.anonymization_run (organization_id, id, executed_by, executed_at, "
            + "retention_years, requested_students, anonymized_students, anonymized_attempts) "
            + "VALUES ('" + TestOrganizations.PRIMARY + "', ?, 'admin', ?, ?, ?, ?, ?)";

    @BeforeAll
    static void migrate() {
        MigratedPostgres.start();
    }

    @AfterEach
    void cleanup() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.anonymization_run");
        }
    }

    @Test
    @DisplayName("D12 - una ejecucion con conteos coherentes se guarda")
    void aConsistentRunIsAccepted() throws SQLException {
        assertThat(insert(5, 3, 2, 4)).isEqualTo(1);
    }

    @Test
    @DisplayName("D12 - una ejecucion sin cambios (re-ejecucion) se guarda con ceros")
    void aRunWithoutChangesIsAccepted() throws SQLException {
        assertThat(insert(5, 1, 0, 0)).isEqualTo(1);
    }

    @Test
    @DisplayName("D13 - un plazo de retencion menor a 1 lo rechaza el CHECK")
    void aZeroRetentionIsRejected() {
        assertCheckViolation(0, 1, 1, 1);
    }

    @Test
    @DisplayName("D12 - mas alumnos anonimizados que pedidos lo rechaza el CHECK")
    void moreAnonymizedThanRequestedIsRejected() {
        assertCheckViolation(5, 1, 2, 2);
    }

    @Test
    @DisplayName("D12 - menos intentos que alumnos anonimizados lo rechaza el CHECK: cada alumno tiene al menos uno")
    void fewerAttemptsThanStudentsIsRejected() {
        assertCheckViolation(5, 3, 3, 2);
    }

    @Test
    @DisplayName("D12 - un conteo negativo lo rechaza el CHECK")
    void aNegativeCountIsRejected() {
        assertCheckViolation(5, -1, 0, 0);
    }

    @Test
    @DisplayName("D12 / CA3 - la tabla no tiene ninguna columna donde guardar un alumno")
    void theTableHasNoColumnForAStudent() throws SQLException {
        final List<String> columns = new ArrayList<>();
        try (Connection owner = MigratedPostgres.asOwner();
             PreparedStatement statement = owner.prepareStatement("SELECT column_name FROM information_schema.columns "
                     + "WHERE table_schema = 'teoricos' AND table_name = 'anonymization_run' ORDER BY ordinal_position");
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                columns.add(rows.getString(1));
            }
        }

        assertThat(columns).containsExactly("id", "executed_by", "executed_at", "retention_years",
                "requested_students", "anonymized_students", "anonymized_attempts", "deleted_at",
                "organization_id");
        assertThat(columns).noneMatch(column -> column.contains("student_id") || column.contains("code"));
    }

    @Test
    @DisplayName("HU19 - existen el indice del historial y el de draft_attempt.student_id")
    void theIndexesExist() throws SQLException {
        final List<String> indexes = new ArrayList<>();
        try (Connection owner = MigratedPostgres.asOwner();
             PreparedStatement statement = owner.prepareStatement("SELECT indexname FROM pg_indexes "
                     + "WHERE schemaname = 'teoricos' AND indexname IN "
                     + "('idx_anonymization_run_executed_at', 'idx_draft_attempt_student_id')");
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                indexes.add(rows.getString(1));
            }
        }

        assertThat(indexes).containsExactlyInAnyOrder("idx_anonymization_run_executed_at", "idx_draft_attempt_student_id");
    }

    @Test
    @DisplayName("HU20 - el usuario de la aplicacion no puede borrar el registro de ejecuciones")
    void theApplicationUserCannotDeleteRuns() throws SQLException {
        insert(5, 1, 1, 1);

        try (Connection app = MigratedPostgres.asAppUser();
             Statement statement = app.createStatement()) {
            final SQLException rejection = assertThrows(SQLException.class,
                    () -> statement.executeUpdate("DELETE FROM teoricos.anonymization_run"));
            assertEquals(INSUFFICIENT_PRIVILEGE, rejection.getSQLState(),
                    "Rechazo, pero no por permisos: " + rejection.getMessage());
        }
    }

    @Test
    @DisplayName("HU19 - el usuario de la aplicacion puede insertar y leer el registro")
    void theApplicationUserCanInsertAndRead() throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement statement = app.prepareStatement(INSERT)) {
            fill(statement, 5, 2, 1, 1);
            assertThat(statement.executeUpdate()).isEqualTo(1);
        }
        try (Connection app = MigratedPostgres.asAppUser();
             Statement statement = app.createStatement();
             ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM teoricos.anonymization_run")) {
            rows.next();
            assertThat(rows.getInt(1)).isEqualTo(1);
        }
    }

    private int insert(final int years, final int requested, final int students, final int attempts) throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             PreparedStatement statement = owner.prepareStatement(INSERT)) {
            fill(statement, years, requested, students, attempts);
            return statement.executeUpdate();
        }
    }

    private void assertCheckViolation(final int years, final int requested, final int students, final int attempts) {
        final SQLException rejection = assertThrows(SQLException.class, () -> insert(years, requested, students, attempts),
                "La base acepto una ejecucion con conteos imposibles");
        assertEquals(CHECK_VIOLATION, rejection.getSQLState(), "Rechazo, pero no por el CHECK: " + rejection.getMessage());
    }

    private static void fill(final PreparedStatement statement, final int years, final int requested, final int students,
                             final int attempts) throws SQLException {
        statement.setObject(1, UUID.randomUUID());
        statement.setTimestamp(2, Timestamp.from(Instant.parse("2031-03-01T03:00:00Z")));
        statement.setInt(3, years);
        statement.setInt(4, requested);
        statement.setInt(5, students);
        statement.setInt(6, attempts);
    }
}
