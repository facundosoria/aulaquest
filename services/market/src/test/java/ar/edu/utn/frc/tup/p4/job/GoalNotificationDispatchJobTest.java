package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.GoalNotificationDispatchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class GoalNotificationDispatchJobTest {

    @Mock
    private GoalNotificationDispatchService dispatchService;

    private GoalNotificationDispatchJob job;

    @BeforeEach
    void setUp() {
        job = new GoalNotificationDispatchJob(dispatchService);
    }

    @Test
    @DisplayName("dispatchNotifications delegates to dispatchService")
    void dispatchNotificationsDelegatesToService() {
        job.dispatchNotifications();
        verify(dispatchService).dispatchPendingNotifications();
    }

    @Test
    @DisplayName("dispatchNotifications swallows RuntimeException and logs warning")
    void dispatchNotificationsSwallowsExceptions() {
        doThrow(new RuntimeException("Database unreachable")).when(dispatchService).dispatchPendingNotifications();

        assertThatCode(() -> job.dispatchNotifications()).doesNotThrowAnyException();
        verify(dispatchService).dispatchPendingNotifications();
    }
}
