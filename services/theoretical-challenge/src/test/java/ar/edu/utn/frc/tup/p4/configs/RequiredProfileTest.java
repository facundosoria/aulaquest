package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.Application;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifica que arrancar sin perfil sea un error ruidoso y no un arranque exitoso
 * con una base de mentira.
 *
 * <p>Es la unica forma de probarlo: sin esta validacion el contexto levanta
 * perfectamente, porque h2 viaja en el jar y Spring Boot le autoconfigura una
 * base embebida. El fallo que se quiere evitar no tiene sintomas.</p>
 */
class RequiredProfileTest {

    @Test
    void startupFailsWithNoActiveProfile() {
        SpringApplicationBuilder app = new SpringApplicationBuilder(Application.class)
                .web(WebApplicationType.NONE);

        Exception failure = assertThrows(Exception.class, () -> {
            try (ConfigurableApplicationContext ctx = app.run("--spring.profiles.active=")) {
                // AssertionError no es Exception: atraviesa el assertThrows y
                // rompe el test, que es lo que queremos si el contexto levanta.
                throw new AssertionError("El contexto arranco sin ningun perfil elegido");
            }
        });

        String causes = causeChain(failure);
        assertTrue(causes.contains("perfil activo"),
                "El arranque fallo, pero no por la falta de perfil: " + causes);
    }

    @Test
    void startupSucceedsWithAChosenProfile() {
        SpringApplicationBuilder app = new SpringApplicationBuilder(Application.class)
                .web(WebApplicationType.NONE);

        try (ConfigurableApplicationContext ctx = app.run("--spring.profiles.active=dev",
                "--eureka.client.enabled=false")) {
            assertTrue(ctx.isRunning());
        }
    }

    @Test
    @DisplayName("Issue #94: la aplicacion completa con prod y variables vacias falla por configuracion")
    void productionWithEmptyVariablesStopsBeforeConnecting() {
        final SpringApplicationBuilder app = new SpringApplicationBuilder(Application.class)
                .web(WebApplicationType.NONE);
        final Exception failure = assertThrows(Exception.class, () -> {
            try (ConfigurableApplicationContext context = app.run("--spring.profiles.active=prod",
                    "--GATEWAY_URL=", "--KAFKA_SERVERS=", "--EUREKA_URL=", "--DB_URL=",
                    "--DB_USER=", "--DB_PASSWORD=", "--APP_CLIENT_SECRET=")) {
                throw new AssertionError("Prod arranco sin configuracion obligatoria");
            }
        });
        assertTrue(causeChain(failure).contains("GATEWAY_URL"),
                "Debe fallar por configuracion obligatoria, sin llegar a conectar a PostgreSQL: " + causeChain(failure));
    }

    private static String causeChain(final Throwable t) {
        StringBuilder sb = new StringBuilder();
        for (Throwable c = t; c != null && sb.length() < 8000; c = c.getCause()) {
            sb.append(c.getClass().getName()).append(": ").append(c.getMessage()).append(" | ");
        }
        return sb.toString();
    }
}
