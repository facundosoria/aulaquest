package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.Application;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifica que una migracion rota carguee el arranque en vez de dejar pasar el
 * servicio con la base a medio migrar.
 *
 * <p>Es la mitad que importa de "Flyway corre al arrancar": que corra se ve en
 * cualquier log, que <em>frene</em> cuando falla solo se ve provocandolo. Si
 * alguien agrega {@code spring.flyway.ignore-migration-patterns} o pone
 * {@code baseline-on-migrate} en true, este test se pone rojo.</p>
 *
 * <p>Usa una migracion invalida propia ({@code db/broken-migration}) y no las
 * reales, que son de PostgreSQL y no tienen por que correr sobre el H2 de los
 * tests.</p>
 */
class FlywayStartupTest {

    @Test
    void aBrokenMigrationStopsStartup() {
        SpringApplicationBuilder app = new SpringApplicationBuilder(Application.class)
                .web(WebApplicationType.NONE);

        // Van como argumentos de linea de comandos y no por .properties(): eso
        // ultimo registra "default properties", la fuente de MENOR precedencia,
        // y el perfil dev --que apaga Flyway-- las pisaba. El test pasaba sin
        // haber corrido una sola migracion.
        String[] args = {
                "--spring.flyway.enabled=true",
                "--spring.flyway.locations=classpath:db/broken-migration",
                "--spring.flyway.schemas=",
                "--spring.flyway.default-schema=",
                "--spring.jpa.hibernate.ddl-auto=none",
                "--spring.datasource.url=jdbc:h2:mem:broken-migration;DB_CLOSE_DELAY=-1",
                "--spring.datasource.driverClassName=org.h2.Driver",
                "--spring.datasource.username=sa",
                "--spring.datasource.password=",
                "--eureka.client.enabled=false",
        };

        Exception failure = assertThrows(Exception.class, () -> {
            try (ConfigurableApplicationContext ctx = app.run(args)) {
                // AssertionError no es Exception: si el contexto arranca, esto
                // atraviesa el assertThrows y rompe el test, que es lo que
                // queremos. No lleva la palabra Flyway a proposito, para no
                // satisfacer la comprobacion de abajo con nuestro propio texto.
                throw new AssertionError("El contexto arranco igual: el arranque no se detiene");
            }
        });

        // Sin esto el test pasaria con cualquier excepcion de arranque -- por
        // ejemplo un datasource mal escrito -- y no probaria nada.
        String causes = causeChain(failure);
        assertTrue(causes.contains("lyway") || causes.contains("broken-migration"),
                "El arranque fallo, pero no por la migracion: " + causes);
    }

    private static String causeChain(Throwable t) {
        StringBuilder sb = new StringBuilder();
        for (Throwable c = t; c != null && sb.length() < 8000; c = c.getCause()) {
            sb.append(c.getClass().getName()).append(": ").append(c.getMessage()).append(" | ");
        }
        return sb.toString();
    }
}
