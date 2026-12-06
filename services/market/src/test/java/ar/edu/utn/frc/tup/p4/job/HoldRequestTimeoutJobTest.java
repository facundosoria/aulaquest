package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.HoldRequestTimeoutService;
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
 * Unit coverage for {@link HoldRequestTimeoutJob} (US-10510): a thin
 * scheduled entry point that delegates to {@link HoldRequestTimeoutService}
 * and never lets an exception escape the scheduler thread.
 */
@ExtendWith(MockitoExtension.class)
class HoldRequestTimeoutJobTest {

    @Mock
    private HoldRequestTimeoutService holdRequestTimeoutService;

    private HoldRequestTimeoutJob job;

    @BeforeEach
    void setUp() {
        job = new HoldRequestTimeoutJob(holdRequestTimeoutService);
    }

    @Test
    @DisplayName("tick delegates to the hold request timeout service exactly once")
    void tick_shouldDelegateToService() {
        job.expireTimedOutHoldRequests();

        verify(holdRequestTimeoutService, times(1)).expireTimedOutHoldRequests();
    }

    @Test
    @DisplayName("tick swallows an exception raised by the service")
    void tick_shouldSwallowException_whenServiceThrows() {
        doThrow(new RuntimeException("boom")).when(holdRequestTimeoutService).expireTimedOutHoldRequests();

        job.expireTimedOutHoldRequests();

        verify(holdRequestTimeoutService, times(1)).expireTimedOutHoldRequests();
    }
}
