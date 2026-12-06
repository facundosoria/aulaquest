package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU06: la clave del usuario de aplicacion se puede rotar. V2 crea el rol una sola vez; la
 * migracion repetible le actualiza la clave cuando cambia el placeholder, en el proximo arranque.
 */
@EnabledIfDockerAvailable
class AppUserPasswordRotationTest {

    private static final String ROTATED = "otra-clave";

    @Test
    @DisplayName("Cambiar la clave en el entorno y volver a migrar cambia la clave del rol")
    void rotatingThePasswordReachesTheRole() throws SQLException {
        MigratedPostgres.start();
        try {
            migrateWith(ROTATED);

            try (Connection connection = DriverManager.getConnection(MigratedPostgres.url(),
                    MigratedPostgres.APP_USER, ROTATED)) {
                assertTrue(connection.isValid(1));
            }
            assertThrows(SQLException.class, MigratedPostgres::asAppUser, "la clave vieja siguio sirviendo");
        } finally {
            // El contenedor es compartido: los demas tests se conectan con la clave de siempre.
            migrateWith(MigratedPostgres.APP_PASSWORD);
        }
    }

    private static void migrateWith(final String password) {
        Flyway.configure()
                .dataSource(MigratedPostgres.url(), MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD)
                .schemas(MigratedPostgres.SCHEMA)
                .defaultSchema(MigratedPostgres.SCHEMA)
                .locations("classpath:db/migration")
                .placeholders(Map.of("app_user", MigratedPostgres.APP_USER, "app_password", password))
                .load()
                .migrate();
    }
}
