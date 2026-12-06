package ar.edu.utn.frc.tup.p4.attempts.worker;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import ar.edu.utn.frc.tup.p4.attempts.service.AutoEvaluationTimeoutSweep;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Unit tests for {@link AutoEvaluationTimeoutWorker}. */
@ExtendWith(MockitoExtension.class)
class AutoEvaluationTimeoutWorkerTest {

    @Mock
    private AutoEvaluationTimeoutSweep sweep;

    @Test
    void runSweepDelegatesToExpireOverdue() {
        AutoEvaluationTimeoutWorker worker = new AutoEvaluationTimeoutWorker(sweep);

        worker.runSweep();

        verify(sweep).expireOverdue();
    }

    @Test
    void runSweepPropagatesSweepFailures() {
        doThrow(new IllegalStateException("sweep failed")).when(sweep).expireOverdue();
        AutoEvaluationTimeoutWorker worker = new AutoEvaluationTimeoutWorker(sweep);

        assertThatThrownBy(worker::runSweep)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("sweep failed");
    }
}
