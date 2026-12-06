package ar.edu.utn.frc.tup.p4;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * PostgreSQL database owned by one test class.
 *
 * <p>Every test class shares a single {@code postgres:16-alpine} container per test JVM and gets
 * its own database on it, so migrations, truncation and row locks stay class-scoped while the
 * container and its {@code initdb} run once instead of once per class.
 */
public final class PostgresTestDatabase {
    private static final String IMAGE = "postgres:16-alpine";
    private static PostgreSQLContainer<?> server;

    private final String name;
    private boolean created;

    private PostgresTestDatabase(String name) {
        this.name = name;
    }

    /** Database named after {@code testClass}, which keeps independently cached classes apart. */
    public static PostgresTestDatabase forClass(Class<?> testClass) {
        return new PostgresTestDatabase(identifier(testClass.getSimpleName()));
    }

    /** Database with an explicit name, for a scenario base that owns its single concrete subclass. */
    public static PostgresTestDatabase forName(String name) {
        return new PostgresTestDatabase(name);
    }

    /** URL of this class database; the first call creates it on the shared server. */
    public String getJdbcUrl() {
        create();
        return jdbcUrl(name);
    }

    public String getUsername() {
        create();
        return server().getUsername();
    }

    public String getPassword() {
        create();
        return server().getPassword();
    }

    private void create() {
        synchronized (this) {
            if (created) {
                return;
            }
            PostgreSQLContainer<?> container = server();
            try (Connection connection = DriverManager.getConnection(
                    container.getJdbcUrl(), container.getUsername(), container.getPassword());
                 Statement statement = connection.createStatement()) {
                statement.execute("CREATE DATABASE \"" + name + "\"");
            } catch (SQLException failure) {
                throw new IllegalStateException("Cannot create PostgreSQL database " + name, failure);
            }
            created = true;
        }
    }

    private static synchronized PostgreSQLContainer<?> server() {
        if (server == null) {
            PostgreSQLContainer<?> container = new PostgreSQLContainer<>(IMAGE);
            container.start();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> stop(container), "postgres-test-server"));
            server = container;
        }
        return server;
    }

    private static String jdbcUrl(String database) {
        return "jdbc:postgresql://" + server().getHost() + ":" + server().getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
                + "/" + database;
    }

    private static void stop(PostgreSQLContainer<?> container) {
        try {
            container.stop();
        } catch (RuntimeException alreadyRemoved) {
            // The resource reaper already deleted it, or Docker is gone: nothing left to clean up.
        }
    }

    private static String identifier(String simpleName) {
        StringBuilder identifier = new StringBuilder(simpleName.length() + 8);
        for (int index = 0; index < simpleName.length(); index++) {
            char current = simpleName.charAt(index);
            if (Character.isUpperCase(current) && index > 0) {
                identifier.append('_');
            }
            identifier.append(Character.toLowerCase(current));
        }
        return identifier.toString();
    }
}
