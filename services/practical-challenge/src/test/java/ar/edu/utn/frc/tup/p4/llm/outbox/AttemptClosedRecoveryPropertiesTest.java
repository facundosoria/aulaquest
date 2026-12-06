package ar.edu.utn.frc.tup.p4.llm.outbox;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class AttemptClosedRecoveryPropertiesTest {
    @Test
    void defaultRecoveryIsDisabledAndBounded() {
        new ApplicationContextRunner().withUserConfiguration(TestConfiguration.class).run(context -> {
            var properties = context.getBean(AttemptClosedRecoveryProperties.class);
            assertThat(properties.enabled()).isFalse();
            assertThat(properties.batchSize()).isEqualTo(25);
            assertThat(properties.maxBatchesPerRun()).isEqualTo(4);
            assertThat(properties.initialDelay()).isEqualTo(Duration.ofSeconds(10));
            assertThat(properties.interval()).isEqualTo(Duration.ofMinutes(1));
        });
    }

    @Test
    void rejectsInvalidDelaysAndScanBounds() {
        assertThatThrownBy(() -> new AttemptClosedRecoveryProperties(true, null, Duration.ofSeconds(1), 1, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AttemptClosedRecoveryProperties(true, Duration.ZERO, Duration.ofSeconds(1), 1, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AttemptClosedRecoveryProperties(true, Duration.ofSeconds(1), Duration.ofSeconds(-1), 1, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AttemptClosedRecoveryProperties(true, Duration.ofSeconds(1), Duration.ofSeconds(1), 0, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AttemptClosedRecoveryProperties(true, Duration.ofSeconds(1), Duration.ofSeconds(1), 1, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void schedulerBeanRequiresAnExplicitOptIn() {
        var runner = new ApplicationContextRunner().withUserConfiguration(AttemptClosedRecoveryJob.class)
                .withBean(MissingAttemptClosedRepository.class, () -> mock(MissingAttemptClosedRepository.class))
                .withBean(AttemptClosedRecoveryService.class, () -> mock(AttemptClosedRecoveryService.class));
        runner.run(context -> assertThat(context).doesNotHaveBean(AttemptClosedRecoveryJob.class));
        runner.withPropertyValues("app.llm.outbox-recovery.enabled=true").run(context -> {
            assertThat(context).hasSingleBean(AttemptClosedRecoveryJob.class);
            assertThat(context.getBean(AttemptClosedRecoveryProperties.class).enabled()).isTrue();
        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AttemptClosedRecoveryProperties.class)
    static class TestConfiguration {
    }
}
