package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.BankHoldReconciliationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Unit coverage for {@link BankHoldReconciliationJob} (change 4, design File
 * Changes): a thin scheduled entry point that delegates to
 * {@link BankHoldReconciliationService} and never lets an exception escape
 * the scheduler thread.
 */
@ExtendWith(MockitoExtension.class)
class BankHoldReconciliationJobTest {

    @Mock
    private BankHoldReconciliationService reconciliationService;

    private BankHoldReconciliationJob job;

    @BeforeEach
    void setUp() {
        job = new BankHoldReconciliationJob(reconciliationService);
    }

    @Test
    @DisplayName("tick delegates to the reconciliation service exactly once")
    void tick_shouldDelegateToService() {
        job.reconcile();

        verify(reconciliationService, times(1)).reconcileLapsedGrantedHolds();
    }

    @Test
    @DisplayName("tick swallows an exception raised by the service")
    void tick_shouldSwallowException_whenServiceThrows() {
        doThrow(new RuntimeException("boom")).when(reconciliationService).reconcileLapsedGrantedHolds();

        job.reconcile();

        verify(reconciliationService, times(1)).reconcileLapsedGrantedHolds();
    }
}
