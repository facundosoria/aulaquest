package ar.edu.utn.frc.tup.p4.migration;

import com.github.dockerjava.api.model.HostConfig;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.BindMode;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.containers.wait.strategy.Wait;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the real Flyway migrations against PostgreSQL, stops before the new
 * version, inserts an existing cohort, then applies the authoring migration.
 * Skipped when Docker is not available.
 */
class CourseCohortAuthoringEnabledMigrationTest {

    private static final String POSTGRES_IMAGE = "postgres:16-alpine";
    private static final String FLYWAY_IMAGE = "flyway/flyway:13.7.0-alpine";
    private static final String MIGRATIONS =
            Path.of("src/main/resources/db/migration").toAbsolutePath().toString();
    private static final String DATABASE = "tpi_course";
    private static final String USER = "tpi_course";
    private static final String PASSWORD = "test-password";
    private static final String INTERNAL_URL = "jdbc:postgresql://postgres:5432/" + DATABASE;
    private static final String BEFORE_AUTHORING = "56";
    private static final String COURSE_TEST_CPU = System.getenv("COURSE_TEST_CPU");

    private static final String INSTITUTION_ID = "01890ef0-7f90-4000-8000-000000000010";
    private static final String BASE_ID = "01890ef0-7f90-4000-8000-000000000011";
    private static final String EXISTING_ID = "01890ef0-7f90-4000-8000-000000000001";
    private static final String NEW_ID = "01890ef0-7f90-4000-8000-000000000002";
    private static final String ACTIVATION_ID = "01890ef0-7f90-4000-8000-000000000020";

    @Test
    void existingRowsDefaultToFalseAndCanBePersistedAsTrue() throws Exception {
        Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(),
                "Docker is not available");

        try (Network network = Network.newNetwork()) {
            GenericContainer<?> postgres = postgres(network);
            try {
                postgres.start();
                migrate(network, BEFORE_AUTHORING);
                AiCalibrationState before;
                try (Connection connection = connect(postgres)) {
                    seedExistingCohort(connection);
                    before = aiCalibrationOf(connection, EXISTING_ID);
                }

                migrate(network, "57");

                try (Connection connection = connect(postgres)) {
                    assertAuthoringColumn(connection);
                    assertEquals(before, aiCalibrationOf(connection, EXISTING_ID));
                    assertSuccessfulHistory(connection, "57");
                }
            } finally {
                postgres.stop();
            }
        }
    }

    private GenericContainer<?> postgres(Network network) {
        return new GenericContainer<>(POSTGRES_IMAGE)
                .withNetwork(network)
                .withNetworkAliases("postgres")
                .withEnv("POSTGRES_DB", DATABASE)
                .withEnv("POSTGRES_USER", USER)
                .withEnv("POSTGRES_PASSWORD", PASSWORD)
                .withExposedPorts(5432)
                .withStartupTimeout(Duration.ofMinutes(2))
                .waitingFor(Wait.forLogMessage(
                        ".*database system is ready to accept connections.*\\s", 2));
    }

    private void migrate(Network network, String target) {
        GenericContainer<?> flyway = new GenericContainer<>(FLYWAY_IMAGE)
                .withNetwork(network)
                .withEnv("JAVA_TOOL_OPTIONS", "-XX:ActiveProcessorCount=1")
                .withFileSystemBind(MIGRATIONS, "/flyway/sql", BindMode.READ_ONLY)
                .withCreateContainerCmdModifier(cmd -> {
                    HostConfig host = cmd.getHostConfig();
                    host.withNanoCPUs(1_000_000_000L);
                    if (COURSE_TEST_CPU != null && !COURSE_TEST_CPU.isBlank()) {
                        host.withCpusetCpus(COURSE_TEST_CPU);
                    }
                    cmd.withEntrypoint("/bin/nice", "-n", "19", "/flyway/flyway");
                })
                .withStartupTimeout(Duration.ofMinutes(5))
                .withStartupCheckStrategy(new OneShotStartupCheckStrategy()
                        .withTimeout(Duration.ofMinutes(5)))
                .withCommand("migrate",
                        "-url=" + INTERNAL_URL,
                        "-user=" + USER,
                        "-password=" + PASSWORD,
                        "-locations=filesystem:/flyway/sql",
                        "-connectRetries=60",
                        "-target=" + target);
        try {
            flyway.start();
        } finally {
            flyway.stop();
        }
    }

    private Connection connect(GenericContainer<?> postgres) throws SQLException {
        String url = "jdbc:postgresql://" + postgres.getHost() + ":"
                + postgres.getMappedPort(5432) + "/" + DATABASE;
        return DriverManager.getConnection(url, USER, PASSWORD);
    }

    private void seedExistingCohort(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO institution (id, name) VALUES ('"
                    + INSTITUTION_ID + "', 'Migration test')");
            statement.execute("INSERT INTO course_base (id, institution_id, name) VALUES ('"
                    + BASE_ID + "', '" + INSTITUTION_ID + "', 'Migration test')");
            statement.execute("INSERT INTO course_cohort "
                    + "(id, course_base_id, status, start_date, end_date, ai_enabled, "
                    + "calibration_status, calibration_activation_id, calibration_event_at, "
                    + "calibration_checked_at) VALUES ('"
                    + EXISTING_ID + "', '" + BASE_ID + "', 'ACTIVE', DATE '2026-03-01', "
                    + "DATE '2026-07-31', TRUE, 'APPROVED', '" + ACTIVATION_ID + "', "
                    + "TIMESTAMPTZ '2026-10-20 18:00:00+00', "
                    + "TIMESTAMPTZ '2026-10-20 18:05:00+00')");
        }
    }

    private AiCalibrationState aiCalibrationOf(Connection connection, String id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT ai_enabled, calibration_status, calibration_activation_id, "
                        + "calibration_event_at, calibration_checked_at, ai_requested_at, "
                        + "ai_requested_by FROM course_cohort WHERE id = ?")) {
            statement.setObject(1, java.util.UUID.fromString(id));
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                return new AiCalibrationState(
                        rows.getBoolean("ai_enabled"),
                        rows.getString("calibration_status"),
                        rows.getString("calibration_activation_id"),
                        rows.getString("calibration_event_at"),
                        rows.getString("calibration_checked_at"),
                        rows.getString("ai_requested_at"),
                        rows.getString("ai_requested_by"));
            }
        }
    }

    private void assertSuccessfulHistory(Connection connection, String version) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT success FROM flyway_schema_history WHERE version = ?")) {
            statement.setString(1, version);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                assertTrue(rows.getBoolean("success"));
                assertFalse(rows.wasNull());
                assertFalse(rows.next(), "more than one history row for version " + version);
            }
        }
    }

    private record AiCalibrationState(boolean aiEnabled, String calibrationStatus,
                                      String activationId, String eventAt, String checkedAt,
                                      String requestedAt, String requestedBy) {
    }

    private void assertAuthoringColumn(Connection connection) throws SQLException {
        assertFalse(authoringOf(connection, EXISTING_ID));
        String[] column = columnValues(connection);
        assertEquals("false", column[0]);
        assertEquals("NO", column[1]);

        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO course_cohort (id, course_base_id, start_date, end_date) "
                    + "VALUES ('" + NEW_ID + "', '" + BASE_ID + "', DATE '2026-08-01', "
                    + "DATE '2026-11-30')");
        }
        assertFalse(authoringOf(connection, NEW_ID));

        assertThrows(SQLException.class, () -> insertNullAuthoring(connection));

        try (Statement statement = connection.createStatement()) {
            statement.execute("UPDATE course_cohort SET authoring_enabled = TRUE WHERE id = '"
                    + EXISTING_ID + "'");
        }
        assertTrue(authoringOf(connection, EXISTING_ID));
    }

    private String[] columnValues(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT is_nullable, column_default FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = 'course_cohort' "
                        + "AND column_name = 'authoring_enabled'");
             ResultSet rows = statement.executeQuery()) {
            assertTrue(rows.next());
            return new String[]{rows.getString("column_default"), rows.getString("is_nullable")};
        }
    }

    private void insertNullAuthoring(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO course_cohort "
                    + "(id, course_base_id, start_date, end_date, authoring_enabled) VALUES ('"
                    + "01890ef0-7f90-4000-8000-000000000003', '" + BASE_ID + "', "
                    + "DATE '2026-12-01', DATE '2027-03-31', NULL)");
        }
    }

    private boolean authoringOf(Connection connection, String id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT authoring_enabled FROM course_cohort WHERE id = ?")) {
            statement.setObject(1, java.util.UUID.fromString(id));
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                boolean value = rows.getBoolean(1);
                assertFalse(rows.wasNull());
                return value;
            }
        }
    }
}
