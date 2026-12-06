package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.support.ResourcePropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Binding and validation of {@link ObservabilityProperties}
 * ({@code market.observability.*}): defaults, environment variables and the
 * rule that a snapshot must be allowed to outlive its refresh interval.
 */
class ObservabilityPropertiesTest {

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withUserConfiguration(ObservabilityProperties.class)
                .withConfiguration(AutoConfigurations.of(
                        PropertyPlaceholderAutoConfiguration.class,
                        ConfigurationPropertiesAutoConfiguration.class));
    }

    /** Runner over the real application.properties (the test profile replaces it). */
    private ApplicationContextRunner mainApplicationPropertiesRunner() {
        return runner().withInitializer(context -> {
            try {
                context.getEnvironment().getPropertySources().addLast(
                        new ResourcePropertySource("file:src/main/resources/application.properties"));
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        });
    }

    @Test
    @DisplayName("defaults: refresh every 15 s, stale after 45 s, queries capped at 2 s")
    void defaults_shouldCarryDocumentedValues() {
        ObservabilityProperties properties = new ObservabilityProperties();

        assertThat(properties.getRefreshInterval()).isEqualTo(Duration.ofSeconds(15));
        assertThat(properties.getStaleness()).isEqualTo(Duration.ofSeconds(45));
        assertThat(properties.getQueryTimeout()).isEqualTo(Duration.ofSeconds(2));
    }

    @Test
    @DisplayName("binding: environment variables of the main application.properties override each value")
    void mainApplicationProperties_shouldBindEnvironmentVariables() {
        mainApplicationPropertiesRunner().run(context -> {
            ObservabilityProperties defaults = context.getBean(ObservabilityProperties.class);
            assertThat(defaults.getRefreshInterval()).isEqualTo(Duration.ofSeconds(15));
            assertThat(defaults.getStaleness()).isEqualTo(Duration.ofSeconds(45));
            assertThat(defaults.getQueryTimeout()).isEqualTo(Duration.ofSeconds(2));
        });
        mainApplicationPropertiesRunner().withPropertyValues(
                "MARKET_OBSERVABILITY_REFRESH_INTERVAL=5s",
                "MARKET_OBSERVABILITY_STALENESS=20s",
                "MARKET_OBSERVABILITY_QUERY_TIMEOUT=500ms").run(context -> {
                    ObservabilityProperties bound = context.getBean(ObservabilityProperties.class);
                    assertThat(bound.getRefreshInterval()).isEqualTo(Duration.ofSeconds(5));
                    assertThat(bound.getStaleness()).isEqualTo(Duration.ofSeconds(20));
                    assertThat(bound.getQueryTimeout()).isEqualTo(Duration.ofMillis(500));
                });
    }

    @Test
    @DisplayName("validation: staleness equal to or below the refresh interval stops the startup")
    void stalenessNotAfterRefreshInterval_shouldStopStartup() {
        runner().withPropertyValues("market.observability.refresh-interval=30s",
                "market.observability.staleness=30s").run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("staleness");
                });
        runner().withPropertyValues("market.observability.refresh-interval=30s",
                "market.observability.staleness=31s").run(context -> assertThat(context).hasNotFailed());
    }

    @ParameterizedTest
    @CsvSource({
        "market.observability.refresh-interval, 0s",
        "market.observability.refresh-interval, 500ms",
        "market.observability.query-timeout, 0s",
        "market.observability.query-timeout, 50ms"})
    @DisplayName("validation: a refresh interval or query timeout below its floor stops the startup")
    void tooSmallValue_shouldStopStartup(String property, String value) {
        runner().withPropertyValues(property + "=" + value).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining("market.observability");
        });
    }
}
