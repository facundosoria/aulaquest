package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.testcontainers.DockerClientFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU117 - La migracion de integrity_contact contra PostgreSQL migrado: la tabla con baja logica, las claves
 * foraneas, el tope del mensaje y la prohibicion de borrar fisicamente para la aplicacion.
 */
@EnabledIf("postgresAvailable")
class IntegrityContactMigrationPostgresTest {

    private static final String SQLSTATE_CHECK = "23514";
    private static final String SQLSTATE_TOO_LONG = "22001";
    private static final String SQLSTATE_FOREIGN_KEY = "23503";
    private static final String SQLSTATE_PRIVILEGE = "42501";
    private static final int MAX_MESSAGE = 500;

    static boolean postgresAvailable() {
        return DockerClientFactory.instance().isDockerAvailable();
    }

    @Test
    @DisplayName("HU117 CA2 - la migracion crea integrity_contact con baja logica, indice y el tope de 500 caracteres")
    void migrationCreatesTheContactTable() throws SQLException {
        MigratedPostgres.start();
        final Fixture fixture = new Fixture();
        try (Connection owner = MigratedPostgres.asOwner()) {
            fixture.insert(owner);
            assertThat(columnExists(owner, "deleted_at")).isTrue();
            assertThat(indexExists(owner, "ix_integrity_contact_flag")).isTrue();

            insertContact(owner, fixture, "Pasa por mi consulta.");
            assertThatThrownBy(() -> insertContact(owner, fixture, ""))
                    .isInstanceOfSatisfying(SQLException.class,
                            error -> assertThat(error.getSQLState()).isEqualTo(SQLSTATE_CHECK));
            // El VARCHAR(500) corta antes que el CHECK: 501 caracteres dan "string data right truncation".
            assertThatThrownBy(() -> insertContact(owner, fixture, "x".repeat(MAX_MESSAGE + 1)))
                    .isInstanceOfSatisfying(SQLException.class,
                            error -> assertThat(error.getSQLState()).isEqualTo(SQLSTATE_TOO_LONG));
            insertContact(owner, fixture, "x".repeat(MAX_MESSAGE));
        } finally {
            fixture.clean();
        }
    }

    @Test
    @DisplayName("HU117 CA2 - un contacto sin alerta o sin evaluacion existente no se guarda")
    void contactNeedsAFlagAndAnEvaluation() throws SQLException {
        MigratedPostgres.start();
        final Fixture fixture = new Fixture();
        try (Connection owner = MigratedPostgres.asOwner()) {
            fixture.insert(owner);
            assertThatThrownBy(() -> insertContactFor(owner, UUID.randomUUID(), fixture.evaluation, "hola"))
                    .isInstanceOfSatisfying(SQLException.class,
                            error -> assertThat(error.getSQLState()).isEqualTo(SQLSTATE_FOREIGN_KEY));
            assertThatThrownBy(() -> insertContactFor(owner, fixture.flag, UUID.randomUUID(), "hola"))
                    .isInstanceOfSatisfying(SQLException.class,
                            error -> assertThat(error.getSQLState()).isEqualTo(SQLSTATE_FOREIGN_KEY));
        } finally {
            fixture.clean();
        }
    }

    @Test
    @DisplayName("HU117 CA2 - la aplicacion no puede borrar un contacto: el historial se da de baja logicamente")
    void applicationCannotDeleteContacts() throws SQLException {
        MigratedPostgres.start();
        final Fixture fixture = new Fixture();
        try (Connection owner = MigratedPostgres.asOwner()) {
            fixture.insert(owner);
            insertContact(owner, fixture, "Pasa por mi consulta.");
            assertThatThrownBy(() -> deleteAsApp(fixture.flag))
                    .isInstanceOfSatisfying(SQLException.class,
                            error -> assertThat(error.getSQLState()).isEqualTo(SQLSTATE_PRIVILEGE));
        } finally {
            fixture.clean();
        }
    }

    private static boolean columnExists(final Connection connection, final String column) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("SELECT count(*) FROM information_schema.columns "
                + "WHERE table_schema = 'teoricos' AND table_name = 'integrity_contact' AND column_name = ?")) {
            query.setString(1, column);
            try (var rows = query.executeQuery()) {
                rows.next();
                return rows.getInt(1) == 1;
            }
        }
    }

    private static boolean indexExists(final Connection connection, final String name) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("SELECT count(*) FROM pg_indexes "
                + "WHERE schemaname = 'teoricos' AND indexname = ?")) {
            query.setString(1, name);
            try (var rows = query.executeQuery()) {
                rows.next();
                return rows.getInt(1) == 1;
            }
        }
    }

    private static void insertContact(final Connection connection, final Fixture fixture, final String message)
            throws SQLException {
        insertContactFor(connection, fixture.flag, fixture.evaluation, message);
    }

    private static void insertContactFor(final Connection connection, final UUID flag, final UUID evaluation,
                                         final String message) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO teoricos.integrity_contact "
                + "(id, flag_id, evaluation_id, actor_id, message, created_at) VALUES (?, ?, ?, 'hu117-teacher', ?, now())")) {
            insert.setObject(1, UUID.randomUUID());
            insert.setObject(2, flag);
            insert.setObject(3, evaluation);
            insert.setString(4, message);
            insert.executeUpdate();
        }
    }

    private static void deleteAsApp(final UUID flag) throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement delete = app.prepareStatement("DELETE FROM teoricos.integrity_contact WHERE flag_id = ?")) {
            delete.setObject(1, flag);
            delete.executeUpdate();
        }
    }

    /** Una entrega cerrada con su alerta, para que el contacto tenga a quien apuntar. */
    private static final class Fixture {
        private final UUID content = UUID.randomUUID();
        private final UUID attempt = UUID.randomUUID();
        private final UUID evaluation = UUID.randomUUID();
        private final UUID flag = UUID.randomUUID();

        void insert(final Connection owner) throws SQLException {
            try (Statement statement = owner.createStatement()) {
                statement.execute("INSERT INTO teoricos.contents (organization_id, id, author_id, total_points, correction, created_at) "
                        + "VALUES ('" + TestOrganizations.PRIMARY + "', '" + content + "', 'hu117-migration', 100.00, 'IMMEDIATE', now())");
                statement.execute("INSERT INTO teoricos.draft_attempt "
                        + "(id, delivery_id, content_id, version, closed, student_id) VALUES ('"
                        + UUID.randomUUID() + "', '" + attempt + "', '" + content + "', NULL, FALSE, 'hu117-student')");
                statement.execute("INSERT INTO teoricos.evaluation (id, delivery_id, content_id, status, correction) "
                        + "VALUES ('" + evaluation + "', '" + UUID.randomUUID() + "', '" + content
                        + "', 'PENDING', 'IMMEDIATE')");
                statement.execute("INSERT INTO teoricos.integrity_flag (id, attempt_id, evaluation_id, item_version_id, "
                        + "code, severity, status, evidence, created_at) VALUES ('" + flag + "', '" + attempt + "', '"
                        + evaluation + "', 1, 'EXTERNAL_PASTE', 'REVIEW', 'OPEN', '{}', now())");
            }
        }

        void clean() throws SQLException {
            try (Connection owner = MigratedPostgres.asOwner(); Statement statement = owner.createStatement()) {
                statement.execute("DELETE FROM teoricos.integrity_contact WHERE flag_id = '" + flag + "'");
                statement.execute("DELETE FROM teoricos.integrity_flag WHERE id = '" + flag + "'");
                statement.execute("DELETE FROM teoricos.evaluation WHERE id = '" + evaluation + "'");
                statement.execute("DELETE FROM teoricos.draft_attempt WHERE delivery_id = '" + attempt + "'");
                statement.execute("DELETE FROM teoricos.contents WHERE id = '" + content + "'");
            }
        }
    }
}
