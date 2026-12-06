package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationSweep;
import ar.edu.utn.frc.tup.p4.attempts.service.SilentAiWaitExpiration;
import ar.edu.utn.frc.tup.p4.attempts.worker.AttemptExpirationWorker;
import org.junit.jupiter.api.Test;

/** Verifies that the scheduled worker triggers the expiration sweep and the silent AI wait cap. */
class AttemptExpirationWorkerTest {

    @Test
    void runSweepClosesTheSilentAiWaitsBeforeTheRegularExpirationSweep() {
        AttemptExpirationSweep sweep = mock(AttemptExpirationSweep.class);
        SilentAiWaitExpiration silentWaits = mock(SilentAiWaitExpiration.class);
        AttemptExpirationWorker worker = new AttemptExpirationWorker(sweep, silentWaits);

        worker.runSweep();

        var order = inOrder(silentWaits, sweep);
        order.verify(silentWaits).expire();
        order.verify(sweep).expireOverdueAttempts();
    }

    @Test
    void aFailureInTheSilentAiWaitCapNeverPreventsTheRegularSweep() {
        AttemptExpirationSweep sweep = mock(AttemptExpirationSweep.class);
        SilentAiWaitExpiration silentWaits = mock(SilentAiWaitExpiration.class);
        doThrow(new IllegalStateException("database down")).when(silentWaits).expire();
        AttemptExpirationWorker worker = new AttemptExpirationWorker(sweep, silentWaits);

        assertThatThrownBy(worker::runSweep).isInstanceOf(IllegalStateException.class);

        verify(sweep).expireOverdueAttempts();
    }
}
