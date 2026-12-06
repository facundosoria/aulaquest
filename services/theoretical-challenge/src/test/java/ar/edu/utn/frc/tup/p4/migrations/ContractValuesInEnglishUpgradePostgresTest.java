package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Los valores guardados en castellano pasan al ingles sin perder filas.
 *
 * <p>Reproduce la actualizacion real: se migra una base hasta la version anterior, se
 * guardan filas con los valores viejos (los tres estados de la outbox, los dos modos de
 * correccion, los tres estados de la evaluacion y una pregunta pendiente con puntaje
 * nulo), se aplica la migracion encima y se verifica cada fila. Un esquema nuevo no
 * probaria nada: no tiene filas viejas que convertir.</p>
 *
 * <p>Usa una base propia dentro del contenedor compartido: dejar la compartida a mitad
 * de las migraciones romperia todos los demas tests de Postgres.</p>
 *
 * <p><strong>Necesita Docker.</strong> Sin Docker JUnit saltea la clase, y saltado
 * quiere decir que la migracion no se verifico en esa corrida.</p>
 */
@EnabledIfDockerAvailable
class ContractValuesInEnglishUpgradePostgresTest {

    /** La migracion que pasa los valores al ingles: la base arranca justo antes. */
    private static final MigrationVersion IN_ENGLISH = MigrationVersion.fromVersion("20261004223701");

    private static final String DATABASE = "teoricos_upgrade_english";
    private static final String AUTHOR = "prof-anterior-english";

    private static final UUID IMMEDIATE_CONTENT = UUID.randomUUID();
    private static final UUID DEFERRED_CONTENT = UUID.randomUUID();

    /** Evaluacion por estado viejo, con el modo de correccion que tenia. */
    private static final Map<String, UUID> EVALUATIONS = new HashMap<>();

    /** Fila de la outbox por estado viejo. */
    private static final Map<String, UUID> OUTBOX_ROWS = new HashMap<>();

    private static String url;
    private static long pendingItem;
    private static long gradedItem;

    @BeforeAll
    static void anOldDatabaseWithSpanishValuesIsUpgraded() throws SQLException {
        MigratedPostgres.start();
        url = MigratedPostgres.url().replaceFirst("/" + MigratedPostgres.SCHEMA + "(\\?|$)", "/" + DATABASE + "$1");
        try (Connection admin = MigratedPostgres.asOwner();
             Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE);
            statement.execute("CREATE DATABASE " + DATABASE);
        }

        flyway(versionBefore(IN_ENGLISH)).migrate();
        try (Connection owner = owner()) {
            insertContent(owner, IMMEDIATE_CONTENT, "INMEDIATA");
            insertContent(owner, DEFERRED_CONTENT, "DIFERIDA");
            final long contentItem = insertContentItem(owner, DEFERRED_CONTENT);

            EVALUATIONS.put("FINAL", insertEvaluation(owner, IMMEDIATE_CONTENT, "FINAL", "INMEDIATA"));
            EVALUATIONS.put("SIN_CORRECCION", insertEvaluation(owner, IMMEDIATE_CONTENT, "SIN_CORRECCION", "INMEDIATA"));
            EVALUATIONS.put("PENDIENTE", insertEvaluation(owner, DEFERRED_CONTENT, "PENDIENTE", "DIFERIDA"));
            pendingItem = insertEvaluationItem(owner, EVALUATIONS.get("PENDIENTE"), contentItem, "PENDIENTE", null);
            gradedItem = insertEvaluationItem(owner, EVALUATIONS.get("FINAL"), contentItem, "FINAL", "40.00");

            for (final String status : new String[] {"PENDIENTE", "PUBLICADO", "FALLIDO"}) {
                OUTBOX_ROWS.put(status, insertOutboxRow(owner, status));
            }
        }

        // Se verifica esta conversion, antes de que v0.5 retire FAILED del contrato.
        flyway(IN_ENGLISH.getVersion()).migrate();
    }

    @AfterAll
    static void dropTheUpgradedDatabase() throws SQLException {
        try (Connection admin = MigratedPostgres.asOwner();
             Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE + " WITH (FORCE)");
        }
    }

    @Test
    void theOutboxKeepsItsRowsWithEnglishColumnsAndStatuses() throws SQLException {
        final Map<String, String> expected = Map.of("PENDIENTE", "PENDING", "PUBLICADO", "PUBLISHED",
                "FALLIDO", "FAILED");
        try (Connection owner = owner();
             PreparedStatement select = owner.prepareStatement(
                     "SELECT status, destination_topic, attempts FROM teoricos.outbox_event WHERE outbox_id = ?")) {
            for (final Map.Entry<String, UUID> row : OUTBOX_ROWS.entrySet()) {
                select.setObject(1, row.getValue());
                try (ResultSet result = select.executeQuery()) {
                    assertTrue(result.next(), "se perdio la fila " + row.getKey());
                    assertEquals(expected.get(row.getKey()), result.getString("status"));
                    assertEquals("challenges.events", result.getString("destination_topic"));
                    assertEquals(2, result.getInt("attempts"));
                }
            }
        }
    }

    @Test
    void theCorrectionModeIsInEnglishInContentsAndEvaluations() throws SQLException {
        try (Connection owner = owner()) {
            assertEquals("IMMEDIATE", value(owner, "SELECT correction FROM teoricos.contents WHERE id = ?",
                    IMMEDIATE_CONTENT));
            assertEquals("DEFERRED", value(owner, "SELECT correction FROM teoricos.contents WHERE id = ?",
                    DEFERRED_CONTENT));
            assertEquals("DEFERRED", value(owner, "SELECT correction FROM teoricos.evaluation WHERE id = ?",
                    EVALUATIONS.get("PENDIENTE")));
            assertEquals("IMMEDIATE", value(owner, "SELECT correction FROM teoricos.evaluation WHERE id = ?",
                    EVALUATIONS.get("FINAL")));
        }
    }

    @Test
    void theEvaluationStatusesMoveToTheEnglishCodes() throws SQLException {
        final Map<String, String> expected = Map.of("FINAL", "FINAL", "SIN_CORRECCION", "NO_ANSWERS",
                "PENDIENTE", "PENDING");
        try (Connection owner = owner()) {
            for (final Map.Entry<String, UUID> evaluation : EVALUATIONS.entrySet()) {
                assertEquals(expected.get(evaluation.getKey()),
                        value(owner, "SELECT status FROM teoricos.evaluation WHERE id = ?", evaluation.getValue()));
            }
            assertEquals("PENDING", value(owner, "SELECT status FROM teoricos.evaluation_item WHERE id = ?",
                    pendingItem));
            assertNull(value(owner, "SELECT points_obtained FROM teoricos.evaluation_item WHERE id = ?",
                    pendingItem));
            assertEquals("FINAL", value(owner, "SELECT status FROM teoricos.evaluation_item WHERE id = ?",
                    gradedItem));
            assertFalse(exists(owner, "SELECT 1 FROM teoricos.evaluation_statuses WHERE code IN "
                    + "('SIN_CORRECCION', 'PENDIENTE')"), "quedaron los codigos viejos");
        }
    }

    @Test
    void theConstraintsRejectTheOldValues() throws SQLException {
        try (Connection owner = owner()) {
            assertThrows(SQLException.class, () -> update(owner,
                    "UPDATE teoricos.outbox_event SET status = 'PENDIENTE' WHERE outbox_id = ?",
                    OUTBOX_ROWS.get("PENDIENTE")));
            assertThrows(SQLException.class, () -> update(owner,
                    "UPDATE teoricos.contents SET correction = 'DIFERIDA' WHERE id = ?", DEFERRED_CONTENT));
            assertThrows(SQLException.class, () -> update(owner,
                    "UPDATE teoricos.evaluation SET correction = 'DIFERIDA' WHERE id = ?",
                    EVALUATIONS.get("PENDIENTE")));
            assertThrows(SQLException.class, () -> update(owner,
                    "UPDATE teoricos.evaluation SET status = 'SIN_CORRECCION' WHERE id = ?",
                    EVALUATIONS.get("SIN_CORRECCION")));
            // Un pendiente con puntaje rompe la regla de HU33, ahora con el codigo nuevo.
            assertThrows(SQLException.class, () -> update(owner,
                    "UPDATE teoricos.evaluation_item SET points_obtained = 10 WHERE id = ?", pendingItem));
        }
    }

    /**
     * La ultima migracion anterior a la indicada, buscada y no escrita a mano.
     *
     * @param version la migracion antes de la que hay que frenar
     * @return la version de la migracion justo anterior
     */
    private static String versionBefore(final MigrationVersion version) {
        return Arrays.stream(flyway(null).info().all())
                .map(MigrationInfo::getVersion)
                .filter(candidate -> candidate != null && candidate.compareTo(version) < 0)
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

    private static Connection owner() throws SQLException {
        return DriverManager.getConnection(url, MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD);
    }

    private static String value(final Connection connection, final String sql, final Object id)
            throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(sql)) {
            select.setObject(1, id);
            try (ResultSet row = select.executeQuery()) {
                assertTrue(row.next(), "no existe la fila " + id);
                return row.getString(1);
            }
        }
    }

    private static boolean exists(final Connection connection, final String sql) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(sql);
             ResultSet row = select.executeQuery()) {
            return row.next();
        }
    }

    private static void update(final Connection connection, final String sql, final Object id)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, id);
            statement.executeUpdate();
        }
    }

    // Los inserts de abajo usan las columnas que tenia el esquema antes de la migracion.

    private static void insertContent(final Connection connection, final UUID id, final String correction)
            throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO teoricos.contents "
                + "(id, author_id, total_points, correction, created_at) VALUES (?, ?, 100.00, ?, now())")) {
            insert.setObject(1, id);
            insert.setString(2, AUTHOR);
            insert.setString(3, correction);
            insert.executeUpdate();
        }
    }

    private static long insertContentItem(final Connection connection, final UUID content) throws SQLException {
        final long item = generatedId(connection,
                "INSERT INTO teoricos.items (author_id) VALUES ('" + AUTHOR + "') RETURNING id");
        final long version = generatedId(connection, "INSERT INTO teoricos.item_versions "
                + "(item_id, version_number, statement, type, payload, criterion) VALUES (" + item
                + ", 1, 'Explique el patron outbox', 'MULTIPLE_CHOICE', '{}', '{}') RETURNING id");
        return generatedId(connection, "INSERT INTO teoricos.content_items "
                + "(content_id, item_version_id, item_order, points) VALUES ('" + content + "', " + version
                + ", 1, 100.00) RETURNING id");
    }

    private static UUID insertEvaluation(final Connection connection, final UUID content, final String status,
                                         final String correction) throws SQLException {
        final UUID id = UUID.randomUUID();
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO teoricos.evaluation "
                + "(id, delivery_id, content_id, status, correction) VALUES (?, ?, ?, ?, ?)")) {
            insert.setObject(1, id);
            insert.setObject(2, UUID.randomUUID());
            insert.setObject(3, content);
            insert.setString(4, status);
            insert.setString(5, correction);
            insert.executeUpdate();
        }
        return id;
    }

    private static long insertEvaluationItem(final Connection connection, final UUID evaluation,
                                             final long contentItem, final String status, final String points)
            throws SQLException {
        return generatedId(connection, "INSERT INTO teoricos.evaluation_item "
                + "(evaluation_id, content_item_id, points_assigned, points_obtained, status) VALUES ('"
                + evaluation + "', " + contentItem + ", 100.00, " + points + ", '" + status + "') RETURNING id");
    }

    private static UUID insertOutboxRow(final Connection connection, final String status) throws SQLException {
        final UUID id = UUID.randomUUID();
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO teoricos.outbox_event "
                + "(outbox_id, event_id, event_type, aggregate_type, aggregate_id, topic_destino, kafka_key, "
                + "payload, status, intentos, created_at) "
                + "VALUES (?, ?, 'CHALLENGE_CORRECTED', 'evaluation', 'agg', 'challenges.events', 'key', "
                + "'{}'::jsonb, ?, 2, now())")) {
            insert.setObject(1, id);
            insert.setObject(2, UUID.randomUUID());
            insert.setString(3, status);
            insert.executeUpdate();
        }
        return id;
    }

    private static long generatedId(final Connection connection, final String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet row = statement.executeQuery(sql)) {
            assertTrue(row.next());
            return row.getLong(1);
        }
    }
}
