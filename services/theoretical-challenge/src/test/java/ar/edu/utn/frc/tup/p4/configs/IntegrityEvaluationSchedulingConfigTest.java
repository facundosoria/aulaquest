package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.events.EventPublishingConfig;
import ar.edu.utn.frc.tup.p4.services.IntegrityEvaluationScheduler;
import ar.edu.utn.frc.tup.p4.services.IntegrityEvaluationJobs;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * Review del PR #106: el barrido de ITG-03 / TRX-02 tiene que quedar programado con su propia opcion,
 * aunque esten apagados la publicacion a Kafka y el barrido de correcciones vencidas (HU82).
 */
class IntegrityEvaluationSchedulingConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(EventPublishingConfig.class, CorrectionExpirationConfig.class,
                    IntegrityEvaluationSchedulingConfig.class, IntegrityEvaluationScheduler.class)
            .withBean(IntegrityEvaluationJobs.class, () -> mock(IntegrityEvaluationJobs.class))
            .withPropertyValues(
                    "app.events.publisher.enabled=false",
                    "app.correction.manual-deadline.sweep-enabled=false",
                    "app.integrity.evaluation.delay=PT30S");

    @Test
    @DisplayName("ITG-03 / TRX-02 - con solo el barrido encendido, su tarea queda programada")
    void theSweepIsScheduledOnItsOwn() {
        runner.withPropertyValues("app.integrity.evaluation.enabled=true")
                .run(context -> {
                    assertThat(context).hasSingleBean(IntegrityEvaluationScheduler.class);
                    assertThat(context.getBeansOfType(ScheduledTaskHolder.class).values())
                            .flatMap(ScheduledTaskHolder::getScheduledTasks)
                            .hasSize(1);
                });
    }

    @Test
    @DisplayName("ITG-03 / TRX-02 - con el barrido apagado no queda nada programado")
    void anOffSweepSchedulesNothing() {
        runner.withPropertyValues("app.integrity.evaluation.enabled=false")
                .run(context -> {
                    assertThat(context).doesNotHaveBean(IntegrityEvaluationScheduler.class);
                    assertThat(context).doesNotHaveBean(ScheduledTaskHolder.class);
                });
    }
    @Test
    @DisplayName("ITG-03: el lote debe ser positivo para que el trabajo pendiente avance")
    void aNonPositiveBatchIsRejected() {
        assertThatThrownBy(() -> new IntegrityEvaluationSettings(0, 10, Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IntegrityEvaluationSettings(-1, 10, Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("ITG-03 (revision PR #187): los reintentos tienen un maximo positivo y una espera no negativa")
    void invalidRetrySettingsAreRejected() {
        assertThatThrownBy(() -> new IntegrityEvaluationSettings(200, 0, Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IntegrityEvaluationSettings(200, 10, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

}
