package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionLoserReleaseService;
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
 * Unit coverage for {@link AuctionLoserReleaseJob} (US #8397, Task #8419): the scheduled
 * entry point delegates one sweep per tick to {@link AuctionLoserReleaseService}
 * and swallows runtime exceptions, so the next tick is the retry.
 */
@ExtendWith(MockitoExtension.class)
class AuctionLoserReleaseJobTest {

    @Mock
    private AuctionLoserReleaseService releaseService;

    private AuctionLoserReleaseJob job;

    @BeforeEach
    void setUp() {
        job = new AuctionLoserReleaseJob(releaseService);
    }

    @Test
    @DisplayName("tick delegates one dispatch sweep to the service")
    void tick_shouldDelegateToService() {
        job.dispatchLoserReleases();

        verify(releaseService, times(1)).dispatchDueReleases();
    }

    @Test
    @DisplayName("tick swallows an exception raised by the loser release service")
    void tick_shouldSwallowException_whenServiceThrows() {
        doThrow(new IllegalStateException("database down")).when(releaseService).dispatchDueReleases();

        assertThatCode(job::dispatchLoserReleases).doesNotThrowAnyException();

        verify(releaseService, times(1)).dispatchDueReleases();
    }
}
