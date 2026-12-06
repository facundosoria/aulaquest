package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.net.URI;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU23 (#4809): la configuracion del token de servicio entra por las variables estandar de la plataforma,
 * y sus tiempos limite, sumados a los de Cursos, dejan margen antes del presupuesto del camino del alumno.
 */
class ServiceTokenPropertiesTest {

    /** Solo el binding de las properties, sin el resto de la aplicacion. */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties({ServiceTokenProperties.class, CoursesClientProperties.class})
    static class Binding {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Binding.class)
            .withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    @DisplayName("HU23 #4809: application.properties toma el id del servicio, sin secreto, y los tiempos documentados")
    void applicationPropertiesDeclareTheDefaults() {
        runner.run(context -> {
            final ServiceTokenProperties properties = context.getBean(ServiceTokenProperties.class);
            assertEquals(URI.create("http://localhost:8080"), properties.gatewayUrl());
            assertEquals("theoretical-challenge-service", properties.clientId());
            assertFalse(properties.hasSecret(), "sin Vault no hay secreto, y el servicio arranca igual");
            assertEquals(Duration.ofMillis(300), properties.connectTimeout());
            assertEquals(Duration.ofMillis(700), properties.readTimeout());
            assertEquals(Duration.ofSeconds(30), properties.refreshMargin());
        });
    }

    @Test
    @DisplayName("HU23 #4809: el secreto y el gateway llegan por las propiedades estandar de la plataforma")
    void standardPropertiesFeedTheTokenClient() {
        runner.withPropertyValues("app.client-id=otro-servicio", "app.client-secret=s3cr3t",
                        "app.gateway-url=http://api-gateway:8080")
                .run(context -> {
                    final ServiceTokenProperties token = context.getBean(ServiceTokenProperties.class);
                    assertEquals("otro-servicio", token.clientId());
                    assertEquals("s3cr3t", token.clientSecret());
                    assertEquals(URI.create("http://api-gateway:8080"), token.gatewayUrl());
                    assertEquals(URI.create("http://api-gateway:8080"),
                            context.getBean(CoursesClientProperties.class).gatewayUrl(),
                            "Cursos y el token salen por el mismo gateway");
                });
    }

    @Test
    @DisplayName("HU23-CA1 #4809: el token y Cursos juntos dejan margen antes del presupuesto de 3 s del alumno")
    void defaultTimeoutsLeaveRoomForTheToken() {
        runner.run(context -> assertDoesNotThrow(() -> context.getBean(CoursesClientProperties.class)
                .requireRoomForToken(context.getBean(ServiceTokenProperties.class))));
    }

    @Test
    @DisplayName("HU23-CA1 #4809: si el token y Cursos juntos no dejan margen, no arranca y nombra las propiedades")
    void timeoutsWithoutRoomForTheTokenStopTheStartup() {
        final CoursesClientProperties courses = new CoursesClientProperties(URI.create("http://api-gateway:8080"),
                Duration.ofMillis(500), Duration.ofSeconds(2), Duration.ofSeconds(30));
        final ServiceTokenProperties token = new ServiceTokenProperties(URI.create("http://api-gateway:8080"),
                "theoretical-challenge-service", "", Duration.ofMillis(200), Duration.ofMillis(300),
                Duration.ofSeconds(30));

        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> courses.requireRoomForToken(token));

        assertTrue(ex.getMessage().contains("app.service-token.read-timeout"), ex.getMessage());
        assertTrue(ex.getMessage().contains("app.clients.courses.read-timeout"), ex.getMessage());
    }

    @ParameterizedTest(name = "{0}={1} no arranca")
    @CsvSource({
        "app.service-token.client-id, ' '",
        "app.service-token.gateway-url, api-gateway",
        "app.service-token.connect-timeout, 0s",
        "app.service-token.read-timeout, -1s",
        "app.service-token.refresh-margin, 0s"
    })
    @DisplayName("HU23 #4809: un valor invalido frena el arranque nombrando la propiedad")
    void invalidValueStopsTheStartupNamingTheProperty(final String property, final String value) {
        runner.withPropertyValues(property + "=" + value)
                .run(context -> {
                    final Throwable failure = context.getStartupFailure();
                    assertNotNull(failure);
                    assertTrue(rootMessage(failure).contains(property), rootMessage(failure));
                });
    }

    private static String rootMessage(final Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getMessage();
    }
}
