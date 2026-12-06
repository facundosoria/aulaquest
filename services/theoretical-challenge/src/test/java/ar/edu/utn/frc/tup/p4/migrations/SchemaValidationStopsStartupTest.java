package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.Application;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU06, escenario 4 - El esquema solo cambia por migracion: con
 * {@code ddl-auto=validate}, una entidad que no coincide con la base frena el
 * arranque en vez de que Hibernate "arregle" el esquema.
 *
 * <p>Mismo razonamiento que FlywayStartupTest: que la property diga
 * {@code validate} se ve leyendo application-prod.properties, que el arranque
 * <em>se detenga</em> solo se ve provocandolo. Si alguien pone {@code update}
 * para salir de un apuro, este test se pone rojo.</p>
 *
 * <p>Necesita Docker y PostgreSQL de verdad: el desajuste se tiene que ver
 * contra el esquema que crean las migraciones reales, no contra el que Hibernate
 * genera solo en H2.</p>
 */
@EnabledIfDockerAvailable
class SchemaValidationStopsStartupTest {

    private static final String MISSING_TABLE = "table_no_migration_creates";

    /**
     * Registra la entidad de mentira solo para este test. Va como fuente extra
     * del contexto y no como una clase anotada del paquete base, para que ningun
     * otro test la levante sin querer.
     */
    @Configuration
    @EntityScan("ar.edu.utn.frc.tup.hu06.entities")
    static class TestEntities {
    }

    @Test
    void scenario4AnEntityThatDoesNotMatchTheSchemaStopsStartup() throws SQLException {
        MigratedPostgres.start();

        SpringApplicationBuilder app = new SpringApplicationBuilder(Application.class, TestEntities.class)
                .web(WebApplicationType.NONE);

        // Como en FlywayStartupTest, van como argumentos de linea de comandos:
        // .properties() los registraria como "default properties", la fuente de
        // menor precedencia, y el application-test.properties del perfil de los
        // tests --que apunta a H2-- los pisaria sin que nada avise.
        String[] args = {
                "--spring.datasource.url=" + MigratedPostgres.url(),
                "--spring.datasource.username=" + MigratedPostgres.APP_USER,
                "--spring.datasource.password=" + MigratedPostgres.APP_PASSWORD,
                "--spring.datasource.driverClassName=org.postgresql.Driver",
                "--spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
                "--spring.jpa.properties.hibernate.default_schema=" + MigratedPostgres.SCHEMA,
                "--spring.jpa.hibernate.ddl-auto=validate",
                // Ya migro el helper, con el usuario dueno. Aca se arranca como
                // arranca el servicio en produccion: con el usuario sin DDL.
                "--spring.flyway.enabled=false",
                "--eureka.client.enabled=false",
        };

        Exception failure = assertThrows(Exception.class, () -> {
            try (ConfigurableApplicationContext ctx = app.run(args)) {
                // AssertionError no es Exception: si el contexto arranca, esto
                // atraviesa el assertThrows y rompe el test, que es lo que
                // queremos.
                throw new AssertionError("El contexto arranco igual: validate no detuvo nada");
            }
        });

        // Sin esto el test pasaria con cualquier excepcion de arranque -- una url
        // mal escrita, por ejemplo -- y no probaria la validacion del esquema.
        String causes = causeChain(failure);
        assertTrue(causes.contains("SchemaManagementException") || causes.contains("missing table"),
                "El arranque fallo, pero no por la validacion del esquema: " + causes);

        assertFalse(theTableExists(), "Hibernate creo la tabla en vez de frenar: la base se modifico");
    }

    /** Espejo del helper de FlywayStartupTest: el mensaje que importa casi nunca esta en la excepcion de arriba. */
    private static String causeChain(Throwable t) {
        StringBuilder sb = new StringBuilder();
        for (Throwable c = t; c != null && sb.length() < 8000; c = c.getCause()) {
            sb.append(c.getClass().getName()).append(": ").append(c.getMessage()).append(" | ");
        }
        return sb.toString();
    }

    private static boolean theTableExists() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement();
             ResultSet row = statement.executeQuery(
                     "SELECT to_regclass('" + MigratedPostgres.SCHEMA + "." + MISSING_TABLE
                             + "') IS NOT NULL")) {
            assertTrue(row.next());
            return row.getBoolean(1);
        }
    }
}
