package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU23-CA3: cuando se deja de llamar a Cursos esta configurado, con los valores del contrato
 * micro-to-micro de SkillHub, y un valor invalido frena el arranque nombrando la propiedad.
 */
class CoursesCircuitBreakerPropertiesTest {

    /** Solo el binding de las properties, sin el resto de la aplicacion. */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(CoursesCircuitBreakerProperties.class)
    static class Binding {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Binding.class);

    @Test
    @DisplayName("HU23-CA3: application.properties abre el breaker con el 50 % de fallos sobre 20 llamadas")
    void applicationPropertiesFollowTheSkillHubContract() {
        runner.withInitializer(new ConfigDataApplicationContextInitializer())
                .run(context -> {
                    final CoursesCircuitBreakerProperties properties =
                            context.getBean(CoursesCircuitBreakerProperties.class);
                    assertEquals(50, properties.failureRateThreshold());
                    assertEquals(20, properties.slidingWindowSize());
                });
    }

    @ParameterizedTest(name = "{0}={1} se acepta")
    @CsvSource({
        "failure-rate-threshold, 1",
        "failure-rate-threshold, 100",
        "sliding-window-size, 1"
    })
    @DisplayName("HU23-CA3: los valores en el borde de lo permitido se aceptan")
    void boundaryValuesAreAccepted(final String property, final String value) {
        runner.withPropertyValues(
                        "app.clients.courses.circuit-breaker.failure-rate-threshold=50",
                        "app.clients.courses.circuit-breaker.sliding-window-size=20",
                        "app.clients.courses.circuit-breaker." + property + "=" + value)
                .run(context -> assertNull(context.getStartupFailure()));
    }

    @ParameterizedTest(name = "{0}={1} no arranca")
    @CsvSource({
        "failure-rate-threshold, 0",
        "failure-rate-threshold, 101",
        "sliding-window-size, 0",
        "sliding-window-size, -5"
    })
    @DisplayName("HU23-CA3: un valor invalido frena el arranque nombrando la propiedad")
    void invalidValueStopsTheStartupNamingTheProperty(final String property, final String value) {
        runner.withPropertyValues(
                        "app.clients.courses.circuit-breaker.failure-rate-threshold=50",
                        "app.clients.courses.circuit-breaker.sliding-window-size=20",
                        "app.clients.courses.circuit-breaker." + property + "=" + value)
                .run(context -> {
                    final Throwable failure = context.getStartupFailure();
                    assertNotNull(failure);
                    Throwable cause = failure;
                    while (cause.getCause() != null) {
                        cause = cause.getCause();
                    }
                    assertTrue(cause.getMessage().contains("app.clients.courses.circuit-breaker." + property),
                            cause.getMessage());
                });
    }
}
