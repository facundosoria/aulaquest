package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.GoalItemDeliveryTimeoutService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for {@link GoalItemDeliveryTimeoutJob} (US-9474 T04).
 */
@ExtendWith(MockitoExtension.class)
class GoalItemDeliveryTimeoutJobTest {

    @Mock
    private GoalItemDeliveryTimeoutService goalItemDeliveryTimeoutService;

    @Test
    @DisplayName("tick delegates to the timeout service exactly once")
    void tick_shouldDelegateToService() {
        new GoalItemDeliveryTimeoutJob(goalItemDeliveryTimeoutService).failOverdueDeliveries();

        verify(goalItemDeliveryTimeoutService, times(1)).failOverdueDeliveries();
    }

    @Test
    @DisplayName("tick swallows an exception raised by the service")
    void tick_shouldSwallowException_whenServiceThrows() {
        doThrow(new RuntimeException("boom")).when(goalItemDeliveryTimeoutService).failOverdueDeliveries();

        new GoalItemDeliveryTimeoutJob(goalItemDeliveryTimeoutService).failOverdueDeliveries();

        verify(goalItemDeliveryTimeoutService, times(1)).failOverdueDeliveries();
    }
}
