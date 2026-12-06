package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionClosureService;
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
 * Unit coverage for {@link AuctionClosureJob} (Task-8417): the scheduled
 * entry point delegates one sweep per tick to {@link AuctionClosureService}
 * and swallows runtime exceptions, so the next tick is the retry.
 */
@ExtendWith(MockitoExtension.class)
class AuctionClosureJobTest {

    @Mock
    private AuctionClosureService closureService;

    private AuctionClosureJob job;

    @BeforeEach
    void setUp() {
        job = new AuctionClosureJob(closureService);
    }

    @Test
    @DisplayName("tick delegates one closing sweep to the service")
    void tick_shouldDelegateToService() {
        job.closeExpiredAuctions();

        verify(closureService, times(1)).closeExpiredAuctions();
    }

    @Test
    @DisplayName("tick swallows an exception raised by the closing service")
    void tick_shouldSwallowException_whenServiceThrows() {
        doThrow(new IllegalStateException("database down")).when(closureService).closeExpiredAuctions();

        assertThatCode(job::closeExpiredAuctions).doesNotThrowAnyException();

        verify(closureService, times(1)).closeExpiredAuctions();
    }
}
