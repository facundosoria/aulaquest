package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import ar.edu.utn.frc.tup.p4.attempts.integration.AsyncProvisioningProperties;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/**
 * Checks the asynchronous practical provisioning tuning: documented defaults, property overrides,
 * and the validation of meaningless values.
 */
class AsyncProvisioningPropertiesTest {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AsyncProvisioningProperties.class)
    static class PropertiesConfig {
    }

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(PropertiesConfig.class);

    @Test
    void bindsDocumentedDefaultsWhenNoPropertyIsPresent() {
        contextRunner.run(context -> {
            AsyncProvisioningProperties properties = context.getBean(AsyncProvisioningProperties.class);

            assertThat(properties.enabled()).isFalse();
            assertThat(properties.intervalMs()).isEqualTo(2500L);
            assertThat(properties.initialDelayMs()).isEqualTo(2500L);
            assertThat(properties.timeout()).isEqualTo(Duration.ofMinutes(2));
            assertThat(properties.batchSize()).isEqualTo(5);
        });
    }

    @Test
    void bindsOverridesFromProperties() {
        contextRunner.withPropertyValues(
                "app.attempts.async-provisioning.enabled=true",
                "app.attempts.async-provisioning.interval-ms=1000",
                "app.attempts.async-provisioning.initial-delay-ms=250",
                "app.attempts.async-provisioning.timeout=PT30S",
                "app.attempts.async-provisioning.batch-size=10").run(context -> {
                    AsyncProvisioningProperties properties = context.getBean(AsyncProvisioningProperties.class);

                    assertThat(properties.enabled()).isTrue();
                    assertThat(properties.intervalMs()).isEqualTo(1000L);
                    assertThat(properties.initialDelayMs()).isEqualTo(250L);
                    assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(30));
                    assertThat(properties.batchSize()).isEqualTo(10);
                });
    }

    @Test
    void directConstructionWithTheDocumentedConstantsIsValid() {
        AsyncProvisioningProperties properties = new AsyncProvisioningProperties(
                false,
                AsyncProvisioningProperties.DEFAULT_INTERVAL_MS,
                AsyncProvisioningProperties.DEFAULT_INITIAL_DELAY_MS,
                AsyncProvisioningProperties.DEFAULT_TIMEOUT,
                AsyncProvisioningProperties.DEFAULT_BATCH_SIZE);

        assertThat(properties.intervalMs()).isEqualTo(2500L);
        assertThat(properties.timeout()).isEqualTo(Duration.ofMinutes(2));
        assertThat(properties.batchSize()).isEqualTo(5);
    }

    @Test
    void rejectsNonPositiveInterval() {
        assertThatIllegalArgumentException().isThrownBy(() -> new AsyncProvisioningProperties(
                false, 0L, 0L, Duration.ofSeconds(1), 1));
    }

    @Test
    void rejectsNegativeInitialDelay() {
        assertThatIllegalArgumentException().isThrownBy(() -> new AsyncProvisioningProperties(
                false, 1000L, -1L, Duration.ofSeconds(1), 1));
    }

    @Test
    void rejectsMissingTimeout() {
        assertThatIllegalArgumentException().isThrownBy(() -> new AsyncProvisioningProperties(
                false, 1000L, 0L, null, 1));
    }

    @Test
    void rejectsNonPositiveTimeout() {
        assertThatIllegalArgumentException().isThrownBy(() -> new AsyncProvisioningProperties(
                false, 1000L, 0L, Duration.ZERO, 1));
    }

    @Test
    void rejectsNonPositiveBatchSize() {
        assertThatIllegalArgumentException().isThrownBy(() -> new AsyncProvisioningProperties(
                false, 1000L, 0L, Duration.ofSeconds(1), 0));
    }
}
