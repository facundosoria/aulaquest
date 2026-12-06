package ar.edu.utn.frc.tup.p4.engine.sweeper;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import org.springframework.context.annotation.Configuration;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Binds the sweeper properties from the real application configuration (not from a bare
 * {@code new EngineSweeperProperties()}), so a value in {@code application.yml} that overrides a Java
 * default cannot go unnoticed.
 */
class EngineSweeperConfigurationBindingTest {

    @Configuration
    @EnableConfigurationProperties(EngineSweeperProperties.class)
    static class Binding {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(Binding.class);

    @Test
    void theApplicationConfigurationBindsTheSameValuesAsTheJavaDefaults() {
        runner.run(context -> {
            EngineSweeperProperties bound = context.getBean(EngineSweeperProperties.class);
            EngineSweeperProperties defaults = new EngineSweeperProperties();

            assertThat(bound.getMaxRetries()).isEqualTo(defaults.getMaxRetries());
            assertThat(bound.getMinAge()).isEqualTo(defaults.getMinAge());
            assertThat(bound.getMaxAge()).isEqualTo(defaults.getMaxAge());
            assertThat(bound.getRetryBackoffMultiplier()).isEqualTo(defaults.getRetryBackoffMultiplier());
            assertThat(bound.getMaxRetryInterval()).isEqualTo(defaults.getMaxRetryInterval());
            assertThat(bound.getIntervalMs()).isEqualTo(defaults.getIntervalMs());
            assertThat(bound.getBatchSize()).isEqualTo(defaults.getBatchSize());
        });
    }

    @Test
    void aTwoHourOutageStillGetsADispatchAfterItAndTheWholeWindowFitsInTheMaximumAge() {
        runner.run((AssertableApplicationContext context) -> {
            EngineSweeperProperties bound = context.getBean(EngineSweeperProperties.class);

            Duration lastDispatch = bound.retryDueAfter(bound.getMaxRetries() - 1);
            Duration giveUp = bound.retryDueAfter(bound.getMaxRetries());

            assertThat(lastDispatch).isGreaterThan(Duration.ofHours(2));
            assertThat(giveUp).isLessThan(bound.getMaxAge());
        });
    }
}
