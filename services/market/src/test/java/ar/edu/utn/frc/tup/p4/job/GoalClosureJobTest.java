package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.GoalClosureService;
import ar.edu.utn.frc.tup.p4.services.GoalRecoveryService;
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
 * Unit coverage for {@link GoalClosureJob} (US-9475 T01, T05; tasks #9541, #9545):
 * scheduled entry point delegating to {@link GoalClosureService} and
 * {@link GoalRecoveryService} that swallows runtime exceptions so the scheduler
 * thread is never killed.
 */
@ExtendWith(MockitoExtension.class)
class GoalClosureJobTest {

    @Mock
    private GoalClosureService goalClosureService;

    @Mock
    private GoalRecoveryService goalRecoveryService;

    private GoalClosureJob job;

    @BeforeEach
    void setUp() {
        job = new GoalClosureJob(goalClosureService, goalRecoveryService);
    }

    @Test
    @DisplayName("tick delegates to both goal closure and recovery services exactly once")
    void tick_shouldDelegateToServices() {
        job.closeOverdueGoals();

        verify(goalClosureService, times(1)).closeOverdueGoals();
        verify(goalRecoveryService, times(1)).recoverGoals();
    }

    @Test
    @DisplayName("tick swallows an exception raised by the closure service and still runs recovery")
    void tick_shouldSwallowException_whenClosureServiceThrows() {
        doThrow(new RuntimeException("error")).when(goalClosureService).closeOverdueGoals();

        job.closeOverdueGoals();

        verify(goalClosureService, times(1)).closeOverdueGoals();
        verify(goalRecoveryService, times(1)).recoverGoals();
    }

    @Test
    @DisplayName("tick swallows an exception raised by the recovery service")
    void tick_shouldSwallowException_whenRecoveryServiceThrows() {
        doThrow(new RuntimeException("recovery error")).when(goalRecoveryService).recoverGoals();

        job.closeOverdueGoals();

        verify(goalClosureService, times(1)).closeOverdueGoals();
        verify(goalRecoveryService, times(1)).recoverGoals();
    }
}
