package ar.edu.utn.frc.tup.p4.attempts.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import ar.edu.utn.frc.tup.p4.attempts.service.PracticalAttemptRecovery;
import java.lang.reflect.Method;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

class PracticalAttemptRecoveryWorkerTest {
    private PracticalAttemptRecovery recovery;
    private PracticalAttemptRecoveryWorker worker;

    @BeforeEach
    void setUp() {
        recovery = mock(PracticalAttemptRecovery.class);
        worker = new PracticalAttemptRecoveryWorker(recovery);
    }

    @Test
    void delegatesScheduledWorkToRecovery() {
        worker.reconcile();
        verify(recovery).reconcile();
    }

    @Test
    void preservesRecoveryFailuresForSchedulerObservability() {
        doThrow(new IllegalStateException("recovery failed")).when(recovery).reconcile();

        assertThatThrownBy(worker::reconcile)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("recovery failed");
    }

    @Test
    void declaresThePracticalSchedulingContract() throws NoSuchMethodException {
        Method method = PracticalAttemptRecoveryWorker.class.getMethod("reconcile");
        Scheduled scheduled = method.getAnnotation(Scheduled.class);

        assertThat(scheduled).isNotNull();
        assertThat(scheduled.fixedDelayString())
                .isEqualTo("${app.practical-challenge.reconciliation.interval-ms:60000}");
        assertThat(scheduled.initialDelayString())
                .isEqualTo("${app.practical-challenge.reconciliation.initial-delay-ms:60000}");
        assertThat(scheduled.scheduler()).isEqualTo("attemptRecoveryTaskScheduler");
    }

    @Test
    void isEnabledOnlyByThePracticalReconciliationFlag() {
        assertThat(PracticalAttemptRecoveryWorker.class.getAnnotation(Component.class)).isNotNull();
        ConditionalOnProperty condition = PracticalAttemptRecoveryWorker.class
                .getAnnotation(ConditionalOnProperty.class);

        assertThat(condition).isNotNull();
        assertThat(condition.prefix()).isEqualTo("app.practical-challenge.reconciliation");
        assertThat(condition.name()).containsExactly("enabled");
        assertThat(condition.havingValue()).isEqualTo("true");
    }
}
