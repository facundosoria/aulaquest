package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.OutboxRelayTrigger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/**
 * GitHub #358 / Task #14241: the scheduled tick is the fallback and goes through the same runner as the after-commit
 * wake, so a tick and a woken run never overlap.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("GitHub #358 / Task #14241: OutboxRelayJob")
class OutboxRelayJobTest {

    @Mock
    private OutboxRelayTrigger relayTrigger;

    @InjectMocks
    private OutboxRelayJob job;

    @Test
    @DisplayName("each tick requests a run from the runner instead of relaying on the scheduler thread")
    void tick_should_requestARunFromTheRunner() {
        job.relay();

        verify(relayTrigger).requestRun();
        verifyNoMoreInteractions(relayTrigger);
    }
}
