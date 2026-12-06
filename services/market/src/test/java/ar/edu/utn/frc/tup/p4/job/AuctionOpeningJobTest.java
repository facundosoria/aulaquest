package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionOpeningService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Unit coverage for {@link AuctionOpeningJob} (US-8394 T03, Task-8410): the
 * scheduled entry point delegates one sweep per tick to
 * {@link AuctionOpeningService} and swallows runtime exceptions, so the next
 * tick is the retry and the scheduler thread is never killed.
 */
@ExtendWith(MockitoExtension.class)
class AuctionOpeningJobTest {

    @Mock
    private AuctionOpeningService openingService;

    private AuctionOpeningJob job;

    @BeforeEach
    void setUp() {
        job = new AuctionOpeningJob(openingService);
    }

    @Test
    @DisplayName("tick delegates one opening sweep to the service")
    void tick_shouldDelegateToService() {
        job.openDueAuctions();

        verify(openingService, times(1)).openDueAuctions();
    }

    @Test
    @DisplayName("tick swallows an exception raised by the opening service")
    void tick_shouldSwallowException_whenServiceThrows() {
        doThrow(new IllegalStateException("database down")).when(openingService).openDueAuctions();

        assertThatCode(job::openDueAuctions).doesNotThrowAnyException();

        verify(openingService, times(1)).openDueAuctions();
    }
}
