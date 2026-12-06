package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.GoalClosingSoonService;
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
@DisplayName("GoalClosingSoonJob unit tests")
class GoalClosingSoonJobTest {

    @Mock
    private GoalClosingSoonService goalClosingSoonService;

    private GoalClosingSoonJob job;

    @BeforeEach
    void setUp() {
        job = new GoalClosingSoonJob(goalClosingSoonService);
    }

    @Test
    @DisplayName("notifyClosingSoon delegates to goalClosingSoonService")
    void notifyClosingSoonDelegatesToService() {
        job.notifyClosingSoon();
        verify(goalClosingSoonService).notifyClosingSoon();
    }

    @Test
    @DisplayName("notifyClosingSoon swallows RuntimeException and logs warning")
    void notifyClosingSoonSwallowsExceptions() {
        doThrow(new RuntimeException("Database unreachable")).when(goalClosingSoonService).notifyClosingSoon();

        assertThatCode(() -> job.notifyClosingSoon()).doesNotThrowAnyException();
        verify(goalClosingSoonService).notifyClosingSoon();
    }
}
