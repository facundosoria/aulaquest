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
 * Runs every Flyway migration on an empty PostgreSQL, as the new platform
 * does, and checks the streak settings table: one row per cohort, the rules of
 * the contract as constraints, and gone with its cohort. Skipped when Docker
 * is not available.
 */
class CourseCohortStreakSettingsMigrationTest {

    private static final String POSTGRES_IMAGE = "postgres:16-alpine";
    private static final String FLYWAY_IMAGE = "flyway/flyway:13.7.0-alpine";
    private static final String MIGRATIONS =
            Path.of("src/main/resources/db/migration").toAbsolutePath().toString();
    private static final String DATABASE = "tpi_course";
    private static final String USER = "tpi_course";
    private static final String PASSWORD = "test-password";
    private static final String INTERNAL_URL = "jdbc:postgresql://postgres:5432/" + DATABASE;
    private static final String STREAK_SETTINGS = "72";
    private static final String COURSE_TEST_CPU = System.getenv("COURSE_TEST_CPU");

    private static final UUID ORGANIZATION_ID = UUID.fromString("01890ef0-7f90-4000-8000-000000000020");
    private static final UUID INSTITUTION_ID = UUID.fromString("01890ef0-7f90-4000-8000-000000000021");
    private static final UUID BASE_ID = UUID.fromString("01890ef0-7f90-4000-8000-000000000022");
    private static final UUID COHORT_ID = UUID.fromString("01890ef0-7f90-4000-8000-000000000023");

    private static final String VALID_ROW = "INSERT INTO course_cohort_streak_settings ("
            + "course_cohort_id, timezone, "
            + "daily_goal_enabled, daily_goal_target_challenges, daily_goal_bonus_xp, daily_goal_bonus_coins, "
            + "daily_streak_enabled, daily_streak_day_rule, daily_streak_min_days, daily_streak_bonus_xp, "
            + "daily_streak_bonus_coins, daily_streak_boost_every, daily_streak_boost_step_percent, "
            + "daily_streak_boost_max_percent, "
            + "challenge_streak_enabled, challenge_streak_min_challenges, challenge_streak_bonus_xp, "
            + "challenge_streak_bonus_coins, challenge_streak_boost_every, "
            + "challenge_streak_boost_step_percent, challenge_streak_boost_max_percent, updated_at) VALUES ("
            + "'" + COHORT_ID + "', 'America/Argentina/Cordoba', "
            + "true, %s, 50, 100, "
            + "true, '%s', 3, 20, 40, 10, 5, 30, "
            + "false, 3, %s, 10, 5, 1, 20, now())";

    @Test
    void anEmptyDatabaseGetsOneRowPerCohortWithTheRulesOfTheContract() throws Exception {
        Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(),
                "Docker is not available");

        try (Network network = Network.newNetwork()) {
            GenericContainer<?> postgres = postgres(network);
            try {
                postgres.start();
                migrate(network, STREAK_SETTINGS);

                try (Connection connection = connect(postgres)) {
                    assertSuccessfulHistory(connection, STREAK_SETTINGS);
                    seedCohort(connection);

                    assertThrows(SQLException.class, () -> update(connection, row("0", "ANY_PASSED", "5")),
                            "the daily goal needs at least one challenge");
                    assertThrows(SQLException.class, () -> update(connection, row("3", "WEEKLY", "5")),
                            "the day rule is ANY_PASSED or DAILY_GOAL");
                    assertThrows(SQLException.class, () -> update(connection, row("3", "DAILY_GOAL", "-1")),
                            "a bonus is never negative");

                    update(connection, row("3", "DAILY_GOAL", "5"));
                    assertEquals(1, settingsRows(connection));
                    assertThrows(SQLException.class, () -> update(connection, row("4", "ANY_PASSED", "5")),
                            "a cohort has one row");

                    update(connection, "DELETE FROM course_cohort WHERE id = '" + COHORT_ID + "'");
                    assertEquals(0, settingsRows(connection));
                }
            } finally {
                postgres.stop();
            }
        }
    }

    private static String row(String target, String dayRule, String challengeXp) {
        return String.format(VALID_ROW, target, dayRule, challengeXp);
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

    private void seedCohort(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO institution (id, name) VALUES ('"
                    + INSTITUTION_ID + "', 'Streak migration test')");
            statement.execute("INSERT INTO course_base (id, institution_id, organization_id, name) VALUES ('"
                    + BASE_ID + "', '" + INSTITUTION_ID + "', '" + ORGANIZATION_ID
                    + "', 'Streak migration test')");
            statement.execute("INSERT INTO course_cohort "
                    + "(id, course_base_id, status, start_date, end_date) VALUES ('"
                    + COHORT_ID + "', '" + BASE_ID + "', 'ACTIVE', DATE '2026-03-01', "
                    + "DATE '2026-07-31')");
        }
    }

    private int settingsRows(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT count(*) FROM course_cohort_streak_settings WHERE course_cohort_id = ?")) {
            statement.setObject(1, COHORT_ID);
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
