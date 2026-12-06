package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;

/**
 * HU107-CA1 - Tests unitarios de {@link CorrectionExpirationScheduler} (HU82, HU96).
 *
 * <p>Se llama a {@code run()} a mano: el {@code @Scheduled} esta apagado en los tests.</p>
 */
@ExtendWith(MockitoExtension.class)
class CorrectionExpirationSchedulerTest {

    /** El barrido de vencimientos de HU82. */
    @Mock
    private CorrectionExpirationSweep sweep;

    /** El traspaso a la IA de HU96. */
    @Mock
    private CorrectionHandoffSweep handoff;

    @Test
    @DisplayName("HU107-CA1 · HU96: el traspaso a la IA corre antes que el vencimiento de HU82")
    void run_runsTheHandoffBeforeTheExpiration() {
        new CorrectionExpirationScheduler(sweep, handoff).run();

        final InOrder order = inOrder(handoff, sweep);
        order.verify(handoff).run();
        order.verify(sweep).expireDue();
    }

    @Test
    @DisplayName("HU107-CA1 · HU96: si falla el traspaso, el vencimiento de HU82 corre igual y el error no sale del scheduler")
    void run_aFailingHandoffDoesNotSkipTheExpiration() {
        doThrow(new IllegalStateException("kafka caido")).when(handoff).run();

        assertThatCode(() -> new CorrectionExpirationScheduler(sweep, handoff).run()).doesNotThrowAnyException();

        verify(sweep).expireDue();
    }
}
