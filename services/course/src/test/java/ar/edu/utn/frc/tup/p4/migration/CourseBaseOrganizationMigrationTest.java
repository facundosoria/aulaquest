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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs every real Flyway migration against an empty PostgreSQL: the organization column is
 * born NOT NULL with no default, so a row written without organization context fails instead
 * of landing in another tenant. Skipped when Docker is not available.
 */
class CourseBaseOrganizationMigrationTest {

    private static final String POSTGRES_IMAGE = "postgres:16-alpine";
    private static final String FLYWAY_IMAGE = "flyway/flyway:13.7.0-alpine";
    private static final String MIGRATIONS =
            Path.of("src/main/resources/db/migration").toAbsolutePath().toString();
    private static final String DATABASE = "tpi_course";
    private static final String USER = "tpi_course";
    private static final String PASSWORD = "test-password";
    private static final String INTERNAL_URL = "jdbc:postgresql://postgres:5432/" + DATABASE;
    private static final String COURSE_TEST_CPU = System.getenv("COURSE_TEST_CPU");

    @Test
    void courseBaseOrganizationIsRequiredAndHasNoDefault() throws Exception {
        Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(),
                "Docker is not available");

        try (Network network = Network.newNetwork()) {
            GenericContainer<?> postgres = postgres(network);
            try {
                postgres.start();
                migrate(network, "latest");
                try (Connection connection = connect(postgres)) {
                    assertEquals(0, count(connection, "SELECT count(*) FROM course_base"));
                    try (ResultSet column = connection.createStatement().executeQuery(
                            "SELECT is_nullable, column_default FROM information_schema.columns "
                                    + "WHERE table_name = 'course_base' AND column_name = 'organization_id'")) {
                        assertTrue(column.next());
                        assertEquals("NO", column.getString("is_nullable"));
                        assertNull(column.getString("column_default"));
                    }
                    assertThrows(SQLException.class, () -> update(connection,
                            "INSERT INTO course_base (id, institution_id, name) "
                                    + "SELECT gen_random_uuid(), id, 'No organization' FROM institution LIMIT 1"));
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

    private long count(Connection connection, String sql) throws SQLException {
        try (ResultSet rows = connection.createStatement().executeQuery(sql)) {
            assertTrue(rows.next());
            return rows.getLong(1);
        }
    }

    private void update(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
