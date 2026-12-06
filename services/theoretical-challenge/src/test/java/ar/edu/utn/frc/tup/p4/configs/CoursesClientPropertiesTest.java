package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.net.URI;
import java.time.Duration;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU23-CA1: la consulta al Tema 02 tiene sus tiempos limite configurados explicitamente, y un valor
 * invalido frena el arranque nombrando la propiedad en lugar de descubrirse cuando Cursos se cae.
 */
class CoursesClientPropertiesTest {

    /** Solo el binding de las properties, sin el resto de la aplicacion. */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(CoursesClientProperties.class)
    static class Binding {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Binding.class);

    private ApplicationContextRunner valid() {
        return runner.withPropertyValues(
                "app.clients.courses.gateway-url=http://api-gateway:8080",
                "app.clients.courses.connect-timeout=500ms",
                "app.clients.courses.read-timeout=2s",
                "app.clients.courses.retry-after=30s");
    }

    @Test
    @DisplayName("HU23-CA1: application.properties fija los tiempos limite que documenta la HU")
    void applicationPropertiesDeclareTheTimeouts() {
        runner.withInitializer(new ConfigDataApplicationContextInitializer())
                .run(context -> {
                    final CoursesClientProperties properties = context.getBean(CoursesClientProperties.class);
                    assertEquals(URI.create("http://localhost:8080"), properties.gatewayUrl());
                    assertEquals(Duration.ofMillis(300), properties.connectTimeout());
                    assertEquals(Duration.ofMillis(1500), properties.readTimeout());
                    assertEquals(Duration.ofSeconds(30), properties.retryAfter());
                });
    }

    @Test
    @DisplayName("HU23-CA1: los tiempos limite dejan margen antes del presupuesto de 3 s del camino del alumno")
    void defaultTimeoutsLeaveMarginBeforeTheStudentPathBudget() {
        runner.withInitializer(new ConfigDataApplicationContextInitializer())
                .run(context -> {
                    final CoursesClientProperties properties = context.getBean(CoursesClientProperties.class);
                    final Duration total = properties.connectTimeout().plus(properties.readTimeout());
                    assertTrue(total.compareTo(CoursesClientProperties.STUDENT_PATH_BUDGET) < 0);
                });
    }

    @Test
    @DisplayName("HU23-CA1: una configuracion valida se toma tal cual")
    void validConfigurationBinds() {
        valid().withPropertyValues("app.clients.courses.read-timeout=1500ms")
                .run(context -> {
                    final CoursesClientProperties properties = context.getBean(CoursesClientProperties.class);
                    assertEquals(URI.create("http://api-gateway:8080"), properties.gatewayUrl());
                    assertEquals(Duration.ofMillis(1500), properties.readTimeout());
                });
    }

    @ParameterizedTest(name = "{0}={1} se acepta")
    @CsvSource({
        "read-timeout, 2499ms",
        "retry-after, 1s",
        "gateway-url, https://api-gateway:8443",
        "gateway-url, HTTP://API-GATEWAY:8080"
    })
    @DisplayName("HU23-CA1: los valores en el borde de lo permitido se aceptan")
    void boundaryValuesAreAccepted(final String property, final String value) {
        valid().withPropertyValues("app.clients.courses." + property + "=" + value)
                .run(context -> assertNull(context.getStartupFailure()));
    }

    @ParameterizedTest(name = "sin {0} no arranca")
    @ValueSource(strings = {"connect-timeout", "read-timeout", "retry-after"})
    @DisplayName("HU23-CA1: si falta un tiempo, no arranca y nombra la propiedad")
    void missingTimeStopsTheStartup(final String missing) {
        final ApplicationContextRunner withoutIt = runner.withPropertyValues(
                Stream.of("gateway-url=http://api-gateway:8080", "connect-timeout=500ms",
                                "read-timeout=2s", "retry-after=30s")
                        .filter(entry -> !entry.startsWith(missing + "="))
                        .map(entry -> "app.clients.courses." + entry)
                        .toArray(String[]::new));

        withoutIt.run(context -> assertTrue(rootMessage(context.getStartupFailure())
                .contains("app.clients.courses." + missing)));
    }

    @ParameterizedTest(name = "{0}={1} no arranca")
    @CsvSource({
        "gateway-url, ftp://api-gateway:21",
        "gateway-url, api-gateway",
        "gateway-url, http:/sin-host",
        "connect-timeout, 0s",
        "connect-timeout, -1s",
        "read-timeout, 0s",
        "read-timeout, 2500ms",
        "retry-after, 0s",
        "retry-after, 500ms"
    })
    @DisplayName("HU23-CA1: un valor invalido frena el arranque nombrando la propiedad")
    void invalidValueStopsTheStartupNamingTheProperty(final String property, final String value) {
        valid().withPropertyValues("app.clients.courses." + property + "=" + value)
                .run(context -> {
                    final Throwable failure = context.getStartupFailure();
                    assertNotNull(failure);
                    assertTrue(rootMessage(failure).contains("app.clients.courses." + property),
                            "el mensaje tiene que nombrar la propiedad: " + rootMessage(failure));
                });
    }

    @Test
    @DisplayName("HU23-CA1: sin la direccion del gateway no arranca")
    void missingGatewayUrlStopsTheStartup() {
        runner.withPropertyValues(
                        "app.clients.courses.connect-timeout=500ms",
                        "app.clients.courses.read-timeout=2s",
                        "app.clients.courses.retry-after=30s")
                .run(context -> assertTrue(rootMessage(context.getStartupFailure())
                        .contains("app.clients.courses.gateway-url")));
    }

    private static String rootMessage(final Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getMessage();
    }
}
