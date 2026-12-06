package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.events.EventPublishingConfig;
import ar.edu.utn.frc.tup.p4.services.TimeLimitSubmitScheduler;
import ar.edu.utn.frc.tup.p4.services.TimeLimitSubmitSweep;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Review del PR #106: el barrido de HU102 tiene que quedar programado con su propia opcion,
 * aunque esten apagados la publicacion a Kafka y el barrido de correcciones vencidas (HU82).
 */
class TimeLimitSweepSchedulingConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(EventPublishingConfig.class, CorrectionExpirationConfig.class,
                    TimeLimitSweepSchedulingConfig.class, TimeLimitSubmitScheduler.class)
            .withBean(TimeLimitSubmitSweep.class, () -> mock(TimeLimitSubmitSweep.class))
            .withPropertyValues(
                    "app.events.publisher.enabled=false",
                    "app.correction.manual-deadline.sweep-enabled=false",
                    "app.attempts.time-limit-sweep.delay=PT30S");

    @Test
    @DisplayName("HU102 - con solo el barrido encendido, su tarea queda programada")
    void theSweepIsScheduledOnItsOwn() {
        runner.withPropertyValues("app.attempts.time-limit-sweep.enabled=true")
                .run(context -> {
                    assertThat(context).hasSingleBean(TimeLimitSubmitScheduler.class);
                    assertThat(context.getBeansOfType(ScheduledTaskHolder.class).values())
                            .flatMap(ScheduledTaskHolder::getScheduledTasks)
                            .hasSize(1);
                });
    }

    @Test
    @DisplayName("HU102 - con el barrido apagado no queda nada programado")
    void anOffSweepSchedulesNothing() {
        runner.withPropertyValues("app.attempts.time-limit-sweep.enabled=false")
                .run(context -> {
                    assertThat(context).doesNotHaveBean(TimeLimitSubmitScheduler.class);
                    assertThat(context).doesNotHaveBean(ScheduledTaskHolder.class);
                });
    }
}
