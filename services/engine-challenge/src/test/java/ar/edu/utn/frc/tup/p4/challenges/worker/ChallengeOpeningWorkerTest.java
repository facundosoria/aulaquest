package ar.edu.utn.frc.tup.p4.challenges.worker;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeOpeningSweep;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Unit tests for {@link ChallengeOpeningWorker}. */
@ExtendWith(MockitoExtension.class)
class ChallengeOpeningWorkerTest {

    @Mock
    private ChallengeOpeningSweep sweep;

    @Test
    void runDelegatesToPublishDue() {
        ChallengeOpeningWorker worker = new ChallengeOpeningWorker(sweep);

        worker.run();

        verify(sweep).publishDue();
    }

    @Test
    void runPropagatesSweepFailures() {
        when(sweep.publishDue()).thenThrow(new IllegalStateException("database unavailable"));
        ChallengeOpeningWorker worker = new ChallengeOpeningWorker(sweep);

        assertThatThrownBy(worker::run)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("database unavailable");
    }
}
