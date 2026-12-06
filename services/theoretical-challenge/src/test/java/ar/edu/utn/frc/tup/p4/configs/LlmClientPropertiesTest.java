package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.ResourcePropertySource;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU91 / HU107-CA1: la sugerencia del Tema 07 ({@code llm-service}) sale fuera del camino del alumno y su
 * camino con IA puede tardar hasta 15 s, asi que el {@code read-timeout} se le deja en 20 s. El guard de
 * arranque exige que {@code connect-timeout + read-timeout} quede por debajo del corte del gateway, que en
 * produccion es 25 s ({@code GATEWAY_TIMEOUT=25s} en {@code config/api-gateway.env} de
 * {@code tpi-system-compose}), no los 3 s del default del codigo del gateway. Tambien valida el path, la
 * audiencia y el scope al arrancar, nombrando la propiedad.
 */
class LlmClientPropertiesTest {

    private static final URI GATEWAY = URI.create("http://api-gateway:8080");

    private static final Duration CONNECT = Duration.ofMillis(500);

    private static final Duration READ = Duration.ofSeconds(2);

    private static final String PATH = "/v1/courses/{courseCohortId}/open-answer-corrections";

    /** Solo el binding de las properties, sin el resto de la aplicacion. */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(LlmClientProperties.class)
    static class Binding {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Binding.class);

    private ApplicationContextRunner valid() {
        return runner.withPropertyValues(
                "app.clients.llm.gateway-url=http://api-gateway:8080",
                "app.clients.llm.connect-timeout=300ms",
                "app.clients.llm.read-timeout=20s",
                "app.clients.llm.open-answer-path=/api/llm/v1/courses/{courseCohortId}/open-answer-corrections",
                "app.clients.llm.audience=llm-service",
                "app.clients.llm.scope=llm.open-answer.grade");
    }

    @Test
    @DisplayName("HU91: el default declarado en application.properties es 20 s, sin fuentes del sistema")
    void applicationPropertiesDefaultIsTwentySeconds() throws IOException {
        // Entorno controlado: se quitan las variables de entorno y las propiedades de sistema para probar el
        // default declarado (${APP_LLM_READ_TIMEOUT:20s}), no un valor que venga del entorno o de -D.
        final StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addLast(
                new ResourcePropertySource(new ClassPathResource("application.properties")));
        assertEquals("20s", environment.resolvePlaceholders("${app.clients.llm.read-timeout}"));
        assertEquals("300ms", environment.resolvePlaceholders("${app.clients.llm.connect-timeout}"));
    }

    @Test
    @DisplayName("HU91: una configuracion valida se toma tal cual")
    void validConfigurationBinds() {
        valid().run(context -> {
            final LlmClientProperties properties = context.getBean(LlmClientProperties.class);
            assertEquals(Duration.ofSeconds(20), properties.readTimeout());
            assertEquals("llm-service", properties.audience());
            assertEquals("llm.open-answer.grade", properties.scope());
        });
    }

    @ParameterizedTest(name = "read-timeout={0} se acepta")
    @ValueSource(strings = {"20s", "24s", "24699ms"})
    @DisplayName("HU91: un read-timeout que deja la suma por debajo de 25 s se acepta")
    void readTimeoutsUnderTheGatewayCutAreAccepted(final String readTimeout) {
        valid().withPropertyValues("app.clients.llm.read-timeout=" + readTimeout)
                .run(context -> assertNull(context.getStartupFailure()));
    }

    @ParameterizedTest(name = "read-timeout={0} no arranca")
    @ValueSource(strings = {"24700ms", "25s", "30s"})
    @DisplayName("HU91: si connect + read llega al corte de 25 s del gateway, no arranca y nombra la propiedad")
    void readTimeoutsReachingTheGatewayCutStopTheStartup(final String readTimeout) {
        valid().withPropertyValues("app.clients.llm.read-timeout=" + readTimeout)
                .run(context -> {
                    final Throwable failure = context.getStartupFailure();
                    assertNotNull(failure);
                    final String message = rootMessage(failure);
                    assertTrue(message.contains("app.clients.llm.read-timeout"),
                            "el mensaje tiene que nombrar la propiedad: " + message);
                    assertTrue(message.contains("25"), "el mensaje tiene que nombrar el corte del gateway: " + message);
                });
    }

    @ParameterizedTest(name = "sin {0} no arranca")
    @ValueSource(strings = {"connect-timeout", "read-timeout"})
    @DisplayName("HU91: si falta un tiempo, no arranca y nombra la propiedad")
    void missingTimeStopsTheStartup(final String missing) {
        final ApplicationContextRunner withoutIt = runner.withPropertyValues(
                Stream.of("gateway-url=http://api-gateway:8080", "connect-timeout=300ms", "read-timeout=20s",
                                "open-answer-path=/api/llm/v1/courses/{courseCohortId}/open-answer-corrections",
                                "audience=llm-service", "scope=llm.open-answer.grade")
                        .filter(entry -> !entry.startsWith(missing + "="))
                        .map(entry -> "app.clients.llm." + entry)
                        .toArray(String[]::new));

        withoutIt.run(context -> assertTrue(rootMessage(context.getStartupFailure())
                .contains("app.clients.llm." + missing)));
    }

    @ParameterizedTest(name = "{0}={1} no arranca")
    @CsvSource({
        "connect-timeout, 0s",
        "connect-timeout, -1s",
        "read-timeout, 0s"
    })
    @DisplayName("HU91: un tiempo no positivo frena el arranque nombrando la propiedad")
    void nonPositiveTimeStopsTheStartupNamingTheProperty(final String property, final String value) {
        valid().withPropertyValues("app.clients.llm." + property + "=" + value)
                .run(context -> {
                    final Throwable failure = context.getStartupFailure();
                    assertNotNull(failure);
                    assertTrue(rootMessage(failure).contains("app.clients.llm." + property),
                            "el mensaje tiene que nombrar la propiedad: " + rootMessage(failure));
                });
    }

    @Test
    @DisplayName("HU107-CA1 · HU91 · una configuracion valida conserva el path y arma el grant")
    void keepsValidValuesAndBuildsGrant() {
        final LlmClientProperties properties =
                new LlmClientProperties(GATEWAY, CONNECT, READ, PATH, "llm-service", "corrections");

        assertThat(properties.openAnswerPath()).isEqualTo(PATH);
        assertThat(properties.grant()).isEqualTo(new ServiceTokenGrant("llm-service", "corrections"));
    }

    @Test
    @DisplayName("HU107-CA1 · HU91 · el path tiene que empezar con / y contener la variable de la cohorte")
    void rejectsInvalidPath() {
        assertThatThrownBy(() -> new LlmClientProperties(GATEWAY, CONNECT, READ, null, "a", "s"))
                .hasMessageContaining("open-answer-path");
        assertThatThrownBy(() -> new LlmClientProperties(GATEWAY, CONNECT, READ, "v1/{courseCohortId}", "a", "s"))
                .hasMessageContaining("open-answer-path");
        assertThatThrownBy(() -> new LlmClientProperties(GATEWAY, CONNECT, READ, "/v1/sin-variable", "a", "s"))
                .hasMessageContaining(LlmClientProperties.COHORT_VARIABLE);
    }

    @Test
    @DisplayName("HU107-CA1 · HU91 · la audiencia es obligatoria")
    void rejectsMissingAudience() {
        assertThatThrownBy(() -> new LlmClientProperties(GATEWAY, CONNECT, READ, PATH, null, "s"))
                .hasMessageContaining("app.clients.llm.audience");
        assertThatThrownBy(() -> new LlmClientProperties(GATEWAY, CONNECT, READ, PATH, "  ", "s"))
                .hasMessageContaining("app.clients.llm.audience");
    }

    @Test
    @DisplayName("HU107-CA1 · HU91 · el scope es obligatorio")
    void rejectsMissingScope() {
        assertThatThrownBy(() -> new LlmClientProperties(GATEWAY, CONNECT, READ, PATH, "a", null))
                .hasMessageContaining("app.clients.llm.scope");
        assertThatThrownBy(() -> new LlmClientProperties(GATEWAY, CONNECT, READ, PATH, "a", ""))
                .hasMessageContaining("app.clients.llm.scope");
    }

    private static String rootMessage(final Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getMessage();
    }
}
