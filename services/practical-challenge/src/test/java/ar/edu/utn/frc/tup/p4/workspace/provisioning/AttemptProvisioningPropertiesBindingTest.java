package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Binding seam of the capacity knobs of the student-workspace provisioning: an operator sets them with
 * environment variables, which Spring Boot relaxed binding maps onto {@code app.attempts.provisioning.*}, and a
 * value the executor cannot run with fails the startup instead of being silently corrected.
 */
class AttemptProvisioningPropertiesBindingTest {

    private static final String PREFIX = "APP_ATTEMPTS_PROVISIONING_";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void withoutVariablesTheCapacityKeepsTheCodeDefaults() {
        runner.run(context -> {
            AttemptProvisioningProperties properties = context.getBean(AttemptProvisioningProperties.class);

            assertThat(properties.getCoreThreads()).isEqualTo(2);
            assertThat(properties.getMaxThreads()).isEqualTo(4);
            assertThat(properties.getQueueCapacity()).isEqualTo(50);
            assertThat(properties.getMaxPreparation()).isEqualTo(Duration.ofMinutes(2));
        });
    }

    @Test
    void theCapacityVariablesReachTheProperties() {
        withEnvironment(Map.of(
                        PREFIX + "CORE_THREADS", "6",
                        PREFIX + "MAX_THREADS", "8",
                        PREFIX + "QUEUE_CAPACITY", "100",
                        PREFIX + "MAX_PREPARATION", "PT5M"))
                .run(context -> {
                    AttemptProvisioningProperties properties = context.getBean(AttemptProvisioningProperties.class);

                    assertThat(properties.getCoreThreads()).isEqualTo(6);
                    assertThat(properties.getMaxThreads()).isEqualTo(8);
                    assertThat(properties.getQueueCapacity()).isEqualTo(100);
                    assertThat(properties.getMaxPreparation()).isEqualTo(Duration.ofMinutes(5));
                });
    }

    @Test
    void aNonPositiveMaxPreparationFailsTheStartup() {
        assertStartupFails(Map.of(PREFIX + "MAX_PREPARATION", "PT0S"), "max-preparation");
    }

    @Test
    void zeroCoreThreadsFailTheStartup() {
        assertStartupFails(Map.of(PREFIX + "CORE_THREADS", "0"), "core-threads");
    }

    @Test
    void maxThreadsBelowCoreThreadsFailTheStartup() {
        assertStartupFails(Map.of(PREFIX + "CORE_THREADS", "6", PREFIX + "MAX_THREADS", "4"), "max-threads");
    }

    @Test
    void aNegativeQueueCapacityFailsTheStartup() {
        assertStartupFails(Map.of(PREFIX + "QUEUE_CAPACITY", "-1"), "queue-capacity");
    }

    @Test
    void anEmptyQueueWithMoreMaxThreadsThanCoreThreadsIsAccepted() {
        withEnvironment(Map.of(PREFIX + "QUEUE_CAPACITY", "0", PREFIX + "MAX_THREADS", "6"))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    AttemptProvisioningProperties properties = context.getBean(AttemptProvisioningProperties.class);
                    assertThat(properties.getQueueCapacity()).isZero();
                    assertThat(properties.getMaxThreads()).isEqualTo(6);
                });
    }

    private void assertStartupFails(Map<String, Object> environment, String property) {
        withEnvironment(environment).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining(property);
        });
    }

    /** Adds the variables as a system-environment source, the one Spring Boot applies relaxed binding to. */
    private ApplicationContextRunner withEnvironment(Map<String, Object> variables) {
        return runner.withInitializer(context -> context.getEnvironment().getPropertySources()
                .addFirst(new SystemEnvironmentPropertySource("testEnvironment", variables)));
    }

    @Configuration
    @EnableConfigurationProperties
    @Import(AttemptProvisioningProperties.class)
    static class PropertiesConfiguration {
    }
}
