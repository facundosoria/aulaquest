package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The sweep is the runtime path that makes a lost capture recoverable. */
class GradingPlanRunRecoveryWorkerTest {

    private final GradingPlanRunRecovery recovery = mock(GradingPlanRunRecovery.class);

    @Test
    void delegatesOneBoundedPass() {
        when(recovery.reconcile(25)).thenReturn(2);

        new GradingPlanRunRecoveryWorker(recovery, 25).recover();

        verify(recovery).reconcile(25);
    }

    @Test
    void aFailedPassIsLoggedInsteadOfEscapingTheScheduler() {
        when(recovery.reconcile(5)).thenThrow(new IllegalStateException("scan failed"));

        new GradingPlanRunRecoveryWorker(recovery, 5).recover();

        verify(recovery).reconcile(5);
    }

    @Test
    void rejectsANonPositiveBatchAndDeclaresItsCadence() throws NoSuchMethodException {
        assertThatThrownBy(() -> new GradingPlanRunRecoveryWorker(recovery, 0))
                .isInstanceOf(IllegalArgumentException.class);

        Method method = GradingPlanRunRecoveryWorker.class.getMethod("recover");
        Scheduled scheduled = method.getAnnotation(Scheduled.class);
        assertThat(scheduled).isNotNull();
        assertThat(scheduled.fixedDelayString()).isEqualTo("${app.grading-plan.recovery-ms:60000}");
        assertThat(scheduled.initialDelayString())
                .isEqualTo("${app.grading-plan.recovery-initial-delay-ms:30000}");
    }
}
