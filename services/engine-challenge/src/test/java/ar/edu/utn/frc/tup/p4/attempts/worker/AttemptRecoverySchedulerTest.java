package ar.edu.utn.frc.tup.p4.attempts.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.service.PracticalAttemptRecovery;
import ar.edu.utn.frc.tup.p4.attempts.service.TheoreticalAttemptRecovery;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ScheduledFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Proves both remote recovery sweeps are registered on
 * {@code attemptRecoveryTaskScheduler} and never on the shared default scheduler.
 * {@code IncomingFactsConfiguration} declares that bean under this name, so a
 * worker pointing at another name would find no scheduler and fail at startup.
 */
class AttemptRecoverySchedulerTest {
    private static final TaskScheduler DEFAULT_SCHEDULER = mock(TaskScheduler.class);
    private static final TaskScheduler RECOVERY_SCHEDULER = mock(TaskScheduler.class);
    private static final MeterRegistry METERS = new SimpleMeterRegistry();

    @BeforeEach
    void returnAFutureForEachScheduledTask() {
        when(RECOVERY_SCHEDULER.scheduleWithFixedDelay(any(Runnable.class), any(Instant.class), any(Duration.class)))
                .thenAnswer(invocation -> mock(ScheduledFuture.class));
    }

    @Test
    void bothRecoverySweepsAreScheduledOnTheDedicatedScheduler() {
        new ApplicationContextRunner()
                .withUserConfiguration(Wiring.class)
                .withBean(PropertySourcesPlaceholderConfigurer.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    verify(RECOVERY_SCHEDULER, times(2))
                            .scheduleWithFixedDelay(any(Runnable.class), any(Instant.class), any(Duration.class));
                    verifyNoInteractions(DEFAULT_SCHEDULER);
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class Wiring {
        @Bean
        TaskScheduler taskScheduler() {
            return DEFAULT_SCHEDULER;
        }

        @Bean
        TaskScheduler attemptRecoveryTaskScheduler() {
            return RECOVERY_SCHEDULER;
        }

        @Bean
        PracticalAttemptRecoveryWorker practicalAttemptRecoveryWorker() {
            return new PracticalAttemptRecoveryWorker(mock(PracticalAttemptRecovery.class));
        }

        @Bean
        TheoreticalAttemptRecoveryWorker theoreticalAttemptRecoveryWorker() {
            return new TheoreticalAttemptRecoveryWorker(mock(TheoreticalAttemptRecovery.class),
                    mock(AttemptGradeRevisionRepository.class), Clock.systemUTC(), METERS);
        }
    }
}
