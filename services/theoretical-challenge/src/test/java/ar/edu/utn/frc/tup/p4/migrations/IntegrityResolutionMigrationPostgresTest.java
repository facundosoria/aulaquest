package ar.edu.utn.frc.tup.p4.migrations;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.testcontainers.DockerClientFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** HU116: la migracion de origenes y del asiento de resoluciones, contra PostgreSQL migrado por Flyway. */
@EnabledIf("postgresAvailable")
class IntegrityResolutionMigrationPostgresTest {

    private static final String INSUFFICIENT_PRIVILEGE = "42501";
    private static final String CHECK_VIOLATION = "23514";

    static boolean postgresAvailable() {
        return DockerClientFactory.instance().isDockerAvailable();
    }

    @Test
    @DisplayName("HU116 CA3: los origenes son una tabla de referencia con INTEGRITY y la FK reemplaza al CHECK viejo")
    void originsBecomeAReferenceTable() throws SQLException {
        MigratedPostgres.start();
        try (Connection owner = MigratedPostgres.asOwner()) {
            assertThat(count(owner, "SELECT count(*) FROM teoricos.rectification_origin WHERE code = 'INTEGRITY'")).isEqualTo(1);
            assertThat(count(owner, "SELECT count(*) FROM teoricos.rectification_origin WHERE code = 'MANUAL_UPDATE'")).isEqualTo(1);
            assertThat(count(owner, "SELECT count(*) FROM teoricos.rectification_origin WHERE code = 'RECALCULATION'")).isEqualTo(1);
            assertThat(count(owner, "SELECT count(*) FROM pg_constraint WHERE conname = 'fk_grade_rectification_origin'")).isEqualTo(1);
            assertThat(count(owner, "SELECT count(*) FROM pg_constraint WHERE conname = 'ck_grade_rectification_origin'")).isZero();
        }
    }

    @Test
    @DisplayName("HU116 CA5: el asiento de resolucion rechaza acciones fuera del contrato y anular sin motivo")
    void resolutionRowsRejectUnknownActionsAndAnnulWithoutReason() throws SQLException {
        MigratedPostgres.start();
        try (Connection owner = MigratedPostgres.asOwner()) {
            assertThatThrownBy(() -> insertResolution(owner, "BOGUS", "motivo"))
                    .isInstanceOf(SQLException.class)
                    .satisfies(error -> assertThat(((SQLException) error).getSQLState()).isEqualTo(CHECK_VIOLATION));
            assertThatThrownBy(() -> insertResolution(owner, "ANNUL_ITEM", null))
                    .isInstanceOf(SQLException.class)
                    .satisfies(error -> assertThat(((SQLException) error).getSQLState()).isEqualTo(CHECK_VIOLATION));
        }
    }

    @Test
    @DisplayName("HU116 CA5: el usuario de la app no modifica ni borra el asiento; solo puede dar de baja deleted_at (HU20)")
    void resolutionRowsAreImmutableForTheApplication() throws SQLException {
        MigratedPostgres.start();
        try (Connection app = MigratedPostgres.asAppUser()) {
            assertThatThrownBy(() -> execute(app, "UPDATE teoricos.integrity_flag_resolution SET reason = 'hack'"))
                    .isInstanceOf(SQLException.class)
                    .satisfies(error -> assertThat(((SQLException) error).getSQLState()).isEqualTo(INSUFFICIENT_PRIVILEGE));
            assertThatThrownBy(() -> execute(app, "DELETE FROM teoricos.integrity_flag_resolution"))
                    .isInstanceOf(SQLException.class)
                    .satisfies(error -> assertThat(((SQLException) error).getSQLState()).isEqualTo(INSUFFICIENT_PRIVILEGE));
            assertThatCode(() -> execute(app,
                    "UPDATE teoricos.integrity_flag_resolution SET deleted_at = now() WHERE false"))
                    .doesNotThrowAnyException();
        }
    }

    private static void insertResolution(final Connection owner, final String action, final String reason)
            throws SQLException {
        try (PreparedStatement insert = owner.prepareStatement("INSERT INTO teoricos.integrity_flag_resolution "
                + "(id, flag_id, evaluation_id, action, reason, actor_id, resolved_at) "
                + "VALUES (?, ?, ?, ?, ?, 'prof-1', now())")) {
            insert.setObject(1, UUID.randomUUID());
            insert.setObject(2, UUID.randomUUID());
            insert.setObject(3, UUID.randomUUID());
            insert.setString(4, action);
            insert.setString(5, reason);
            insert.executeUpdate();
        }
    }

    private static void execute(final Connection connection, final String sql) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.execute();
        }
    }

    private static long count(final Connection connection, final String sql) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement(sql); ResultSet rows = query.executeQuery()) {
            rows.next();
            return rows.getLong(1);
        }
    }
}
