package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.services.IntegritySnapshotRetentionScheduler;
import ar.edu.utn.frc.tup.p4.services.IntegritySnapshotRetentionSweep;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** TST-04: comprobar el registro de la tarea, sin esperar un intervalo real. */
class IntegritySnapshotSchedulingConfigTest {
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void taskRegistrationFollowsItsOwnProperty(final boolean enabled) {
        new ApplicationContextRunner()
                .withUserConfiguration(IntegritySnapshotSchedulingConfig.class, IntegritySnapshotRetentionScheduler.class)
                .withBean(IntegritySnapshotRetentionSweep.class, () -> mock(IntegritySnapshotRetentionSweep.class))
                .withPropertyValues("app.retention.integrity-snapshot-sweep.enabled=" + enabled, "app.retention.integrity-snapshot-sweep.delay=PT24H")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.containsBean("integritySnapshotRetentionScheduler"))
                            .isEqualTo(enabled);
                    assertThat(context.getBeansOfType(ScheduledTaskHolder.class).values())
                            .flatMap(ScheduledTaskHolder::getScheduledTasks).hasSize(enabled ? 1 : 0);
                });
    }
}
