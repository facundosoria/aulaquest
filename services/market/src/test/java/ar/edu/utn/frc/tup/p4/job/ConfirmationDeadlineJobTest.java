package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.ConfirmationDeadlineService;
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
 * Unit coverage for {@link ConfirmationDeadlineJob} (US-7697 T03): a thin
 * scheduled entry point that delegates to {@link ConfirmationDeadlineService}
 * and never lets an exception escape the scheduler thread.
 */
@ExtendWith(MockitoExtension.class)
class ConfirmationDeadlineJobTest {

    @Mock
    private ConfirmationDeadlineService confirmationDeadlineService;

    private ConfirmationDeadlineJob job;

    @BeforeEach
    void setUp() {
        job = new ConfirmationDeadlineJob(confirmationDeadlineService);
    }

    @Test
    @DisplayName("tick delegates to the confirmation deadline service exactly once")
    void tick_shouldDelegateToService() {
        job.rollBackOverdueOrders();

        verify(confirmationDeadlineService, times(1)).rollBackOverdueOrders();
    }

    @Test
    @DisplayName("tick swallows an exception raised by the service")
    void tick_shouldSwallowException_whenServiceThrows() {
        doThrow(new RuntimeException("boom")).when(confirmationDeadlineService).rollBackOverdueOrders();

        job.rollBackOverdueOrders();

        verify(confirmationDeadlineService, times(1)).rollBackOverdueOrders();
    }
}
