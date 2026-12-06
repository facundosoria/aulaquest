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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the real Flyway migrations against PostgreSQL, inserts a historical
 * content row before the material version, then applies the later migrations. Skipped when
 * Docker is not available.
 */
class CourseContentVersionMigrationTest {

    private static final String POSTGRES_IMAGE = "postgres:16-alpine";
    private static final String FLYWAY_IMAGE = "flyway/flyway:13.7.0-alpine";
    private static final String MIGRATIONS =
            Path.of("src/main/resources/db/migration").toAbsolutePath().toString();
    private static final String DATABASE = "tpi_course";
    private static final String USER = "tpi_course";
    private static final String PASSWORD = "test-password";
    private static final String INTERNAL_URL = "jdbc:postgresql://postgres:5432/" + DATABASE;
    private static final String BEFORE_MATERIAL_VERSION = "63";
    private static final String AFTER_REPAIR_COLUMNS = "70";
    private static final String BEFORE_EDIT_REVISION = "88";
    private static final String AFTER_EDIT_REVISION = "89";
    private static final String COURSE_TEST_CPU = System.getenv("COURSE_TEST_CPU");

    private static final UUID ORGANIZATION_ID = UUID.fromString("01890ef0-7f90-4000-8000-000000000009");
    private static final UUID INSTITUTION_ID = UUID.fromString("01890ef0-7f90-4000-8000-000000000010");
    private static final UUID BASE_ID = UUID.fromString("01890ef0-7f90-4000-8000-000000000011");
    private static final UUID COHORT_ID = UUID.fromString("01890ef0-7f90-4000-8000-000000000012");
    private static final UUID CONTENT_ID = UUID.fromString("01890ef0-7f90-4000-8000-000000000013");

    @Test
    void existingRowsGetMaterialRepairAndEditRevisionDefaults() throws Exception {
        Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(),
                "Docker is not available");

        try (Network network = Network.newNetwork()) {
            GenericContainer<?> postgres = postgres(network);
            try {
                postgres.start();
                migrate(network, BEFORE_MATERIAL_VERSION);
                try (Connection connection = connect(postgres)) {
                    seedExistingContent(connection);
                }

                migrate(network, AFTER_REPAIR_COLUMNS);
                try (Connection connection = connect(postgres)) {
                    assertEquals(1, materialVersionOf(connection));
                    assertEquals(0, rowVersionOf(connection));
                    assertFalse(repairAttemptedOf(connection));
                    assertEquals(0, repairAttemptsOf(connection));
                    assertSuccessfulHistory(connection, "68");
                    assertSuccessfulHistory(connection, "69");
                    assertSuccessfulHistory(connection, "70");
                    assertThrows(SQLException.class, () -> update(connection,
                            "UPDATE course_content SET material_version = 0 WHERE id = '" + CONTENT_ID + "'"));
                    assertThrows(SQLException.class, () -> update(connection,
                            "UPDATE course_content SET github_repair_attempts = -1 WHERE id = '"
                                    + CONTENT_ID + "'"));
                    deleteSeededContent(connection);
                }

                migrate(network, BEFORE_EDIT_REVISION);
                try (Connection connection = connect(postgres)) {
                    seedExistingContent(connection, true);
                }
                migrate(network, AFTER_EDIT_REVISION);

                try (Connection connection = connect(postgres)) {
                    assertEquals(0, editRevisionOf(connection));
                    assertSuccessfulHistory(connection, "89");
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

    private void seedExistingContent(Connection connection) throws SQLException {
        seedExistingContent(connection, false);
    }

    private void seedExistingContent(Connection connection, boolean hasOrganizationColumn) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO institution (id, name) VALUES ('"
                    + INSTITUTION_ID + "', 'Version migration test')");
            if (hasOrganizationColumn) {
                statement.execute("INSERT INTO course_base (id, institution_id, organization_id, name) VALUES ('"
                        + BASE_ID + "', '" + INSTITUTION_ID + "', '" + ORGANIZATION_ID
                        + "', 'Version migration test')");
            } else {
                statement.execute("INSERT INTO course_base (id, institution_id, name) VALUES ('"
                        + BASE_ID + "', '" + INSTITUTION_ID + "', 'Version migration test')");
            }
            statement.execute("INSERT INTO course_cohort "
                    + "(id, course_base_id, status, start_date, end_date) VALUES ('"
                    + COHORT_ID + "', '" + BASE_ID + "', 'ACTIVE', DATE '2026-03-01', "
                    + "DATE '2026-07-31')");
            statement.execute("INSERT INTO course_content "
                    + "(id, course_cohort_id, content_kind, title, status, external_url) VALUES ('"
                    + CONTENT_ID + "', '" + COHORT_ID + "', 'LINK', 'Historical link', 'READY', "
                    + "'https://github.com/utn/tp')");
        }
    }

    private void deleteSeededContent(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DELETE FROM course_content WHERE id = '" + CONTENT_ID + "'");
            statement.execute("DELETE FROM course_cohort WHERE id = '" + COHORT_ID + "'");
            statement.execute("DELETE FROM course_base WHERE id = '" + BASE_ID + "'");
            statement.execute("DELETE FROM institution WHERE id = '" + INSTITUTION_ID + "'");
        }
    }

    private int materialVersionOf(Connection connection) throws SQLException {
        return intColumn(connection, "material_version");
    }

    private long rowVersionOf(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT row_version FROM course_content WHERE id = ?")) {
            statement.setObject(1, CONTENT_ID);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                return rows.getLong(1);
            }
        }
    }

    private boolean repairAttemptedOf(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT github_repair_attempted FROM course_content WHERE id = ?")) {
            statement.setObject(1, CONTENT_ID);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                return rows.getBoolean(1);
            }
        }
    }

    private int repairAttemptsOf(Connection connection) throws SQLException {
        return intColumn(connection, "github_repair_attempts");
    }

    private long editRevisionOf(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT edit_revision FROM course_content WHERE id = ?")) {
            statement.setObject(1, CONTENT_ID);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                return rows.getLong(1);
            }
        }
    }

    private int intColumn(Connection connection, String column) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT " + column + " FROM course_content WHERE id = ?")) {
            statement.setObject(1, CONTENT_ID);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                return rows.getInt(1);
            }
        }
    }

    private void update(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void assertSuccessfulHistory(Connection connection, String version) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT success FROM flyway_schema_history WHERE version = ?")) {
            statement.setString(1, version);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                assertTrue(rows.getBoolean("success"));
                assertFalse(rows.next(), "more than one history row for version " + version);
            }
        }
    }
}
