package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Map;

/**
 * Un PostgreSQL con las migraciones reales aplicadas, compartido por los tests
 * que no pueden correr sobre H2.
 *
 * <p>H2 acepta cualquier GRANT y no rechaza un CREATE TABLE por falta de
 * privilegios, asi que todo lo que HU06 quiere probar --que el usuario de
 * aplicacion no puede tocar la estructura-- pasaria en verde sobre H2 sin haber
 * probado nada. Por eso estos tests levantan la misma imagen que el compose.</p>
 *
 * <p>El contenedor es uno solo para toda la JVM y arranca la primera vez que
 * alguien lo pide: levantar uno por clase de test cuesta segundos por cada una y
 * no agrega ninguna garantia. Lo apaga Ryuk cuando termina la JVM.</p>
 *
 * <p>Las migraciones corren con el usuario dueno y con los mismos placeholders
 * que usa produccion (ver application-prod.properties), de manera que lo que se
 * prueba sea la V2 tal como se va a aplicar y no una version de laboratorio.</p>
 */
public final class MigratedPostgres {

    /** La misma imagen que el compose: si produccion cambia de version, esto tambien. */
    private static final String IMAGE = "postgres:16-alpine";

    public static final String SCHEMA = "teoricos";

    /** Dueno de la base: crea el esquema, corre Flyway y es dueno de las tablas. */
    static final String OWNER_USER = "teoricos";
    static final String OWNER_PASSWORD = "teoricos";

    /** El que crea la V2: lee y escribe sobre teoricos, y nada mas. */
    public static final String APP_USER = "teoricos_app";
    public static final String APP_PASSWORD = "test-password";

    private static final PostgreSQLContainer CONTAINER = new PostgreSQLContainer(IMAGE)
            .withDatabaseName(SCHEMA)
            .withUsername(OWNER_USER)
            .withPassword(OWNER_PASSWORD);

    private static boolean migrated;

    private MigratedPostgres() {
    }

    /** Levanta el contenedor y le aplica las migraciones, una sola vez por JVM. */
    public static synchronized void start() {
        if (!CONTAINER.isRunning()) {
            CONTAINER.start();
        }
        if (!migrated) {
            Flyway.configure()
                    .dataSource(CONTAINER.getJdbcUrl(), OWNER_USER, OWNER_PASSWORD)
                    .schemas(SCHEMA)
                    .defaultSchema(SCHEMA)
                    .locations("classpath:db/migration")
                    .placeholders(Map.of("app_user", APP_USER, "app_password", APP_PASSWORD))
                    .load()
                    .migrate();
            migrated = true;
        }
    }

    public static String url() {
        start();
        return CONTAINER.getJdbcUrl();
    }

    /** Conexion con el usuario de aplicacion: es la que usa el servicio en produccion. */
    static Connection asAppUser() throws SQLException {
        return DriverManager.getConnection(url(), APP_USER, APP_PASSWORD);
    }

    /** Conexion con el dueno: la de las migraciones, y la que los tests usan para preparar y verificar. */
    public static Connection asOwner() throws SQLException {
        return DriverManager.getConnection(url(), OWNER_USER, OWNER_PASSWORD);
    }
}
