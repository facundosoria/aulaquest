package ar.edu.utn.frc.tup.p4.testsupport;

import org.testcontainers.containers.Container;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Provides one PostgreSQL server per test JVM and a private database per integration test class. */
public final class SharedPostgresTestDatabase {

    private static final PostgreSQLContainer<?> CONTAINER = new PostgreSQLContainer<>("postgres:16-alpine")
            .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig()
                .withMemory(8L * 1024 * 1024 * 1024)
                .withMemorySwap(10L * 1024 * 1024 * 1024)
                .withNanoCPUs(2_000_000_000L));
    private static final Set<String> CREATED_DATABASES = new HashSet<>();
    private static volatile boolean started;

    private final String databaseName;

    private SharedPostgresTestDatabase(String databaseName) {
        this.databaseName = databaseName;
    }

    /** Returns the database reserved for a test class. */
    public static SharedPostgresTestDatabase forTestClass(Class<?> testClass) {
        String name = testClass.getSimpleName().replaceAll("([a-z0-9])([A-Z])", "$1_$2")
                .replaceAll("[^A-Za-z0-9_]", "_").toLowerCase(Locale.ROOT);
        String databaseName = ("test_" + name).substring(0, Math.min(63, 5 + name.length()));
        return new SharedPostgresTestDatabase(databaseName);
    }

    /** Starts the shared server and provisions this class's isolated database. */
    public void start() {
        ensureDatabase();
    }

    /** Returns this test class's JDBC URL after creating its isolated database. */
    public String getJdbcUrl() {
        ensureDatabase();
        String baseUrl = CONTAINER.getJdbcUrl();
        int queryStart = baseUrl.indexOf('?');
        String query = queryStart < 0 ? "" : baseUrl.substring(queryStart);
        String address = queryStart < 0 ? baseUrl : baseUrl.substring(0, queryStart);
        return address.substring(0, address.lastIndexOf('/') + 1) + databaseName + query;
    }

    /** Returns the shared container's database user. */
    public String getUsername() {
        ensureDatabase();
        return CONTAINER.getUsername();
    }

    /** Returns the shared container's database password. */
    public String getPassword() {
        ensureDatabase();
        return CONTAINER.getPassword();
    }

    /** Returns the PostgreSQL JDBC driver class name. */
    public String getDriverClassName() {
        return "org.postgresql.Driver";
    }

    /** Returns this test class's isolated database name. */
    public String getDatabaseName() {
        return databaseName;
    }

    /** Copies a file into the shared PostgreSQL container. */
    public void copyFileToContainer(MountableFile file, String path) {
        ensureDatabase();
        CONTAINER.copyFileToContainer(file, path);
    }

    /** Executes a command in the shared PostgreSQL container. */
    public Container.ExecResult execInContainer(String... command) throws IOException, InterruptedException {
        ensureDatabase();
        return CONTAINER.execInContainer(command);
    }

    private void ensureDatabase() {
        synchronized (SharedPostgresTestDatabase.class) {
            if (!started) {
                CONTAINER.start();
                Runtime.getRuntime().addShutdownHook(new Thread(CONTAINER::stop,
                        "shared-postgres-test-container-shutdown"));
                started = true;
            }
            if (!CREATED_DATABASES.contains(databaseName)) {
                if (!databaseExists(databaseName)) {
                    try (Connection connection = DriverManager.getConnection(CONTAINER.getJdbcUrl(),
                            CONTAINER.getUsername(), CONTAINER.getPassword());
                            Statement statement = connection.createStatement()) {
                        statement.execute("CREATE DATABASE " + databaseName);
                    } catch (SQLException exception) {
                        throw new IllegalStateException("Could not create test database " + databaseName, exception);
                    }
                }
                CREATED_DATABASES.add(databaseName);
            }
        }
    }

    private static boolean databaseExists(String databaseName) {
        try (Connection connection = DriverManager.getConnection(CONTAINER.getJdbcUrl(),
                CONTAINER.getUsername(), CONTAINER.getPassword());
                var statement = connection.prepareStatement("SELECT 1 FROM pg_database WHERE datname = ?")) {
            statement.setString(1, databaseName);
            try (var result = statement.executeQuery()) {
                return result.next();
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not inspect test database " + databaseName, exception);
        }
    }
}
