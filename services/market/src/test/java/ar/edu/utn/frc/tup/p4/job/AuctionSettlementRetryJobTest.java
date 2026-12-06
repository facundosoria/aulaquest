package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionSettlementRetryService;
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
 * Unit coverage for {@link AuctionSettlementRetryJob} (US #8397, Task #8419): the scheduled
 * entry point delegates one sweep per tick to {@link AuctionSettlementRetryService}
 * and swallows runtime exceptions, so the next tick is the retry.
 */
@ExtendWith(MockitoExtension.class)
class AuctionSettlementRetryJobTest {

    @Mock
    private AuctionSettlementRetryService settlementService;

    private AuctionSettlementRetryJob job;

    @BeforeEach
    void setUp() {
        job = new AuctionSettlementRetryJob(settlementService);
    }

    @Test
    @DisplayName("tick delegates one settlement sweep to the service")
    void tick_shouldDelegateToService() {
        job.retrySettlements();

        verify(settlementService, times(1)).retryDueSteps();
        verify(settlementService).closeSettledAuctions();
    }

    @Test
    @DisplayName("tick swallows an exception raised by the winner settlement service")
    void tick_shouldSwallowException_whenServiceThrows() {
        doThrow(new IllegalStateException("database down")).when(settlementService).retryDueSteps();

        assertThatCode(job::retrySettlements).doesNotThrowAnyException();

        verify(settlementService, times(1)).retryDueSteps();
        verify(settlementService).closeSettledAuctions();
    }
    @Test
    void tick_shouldSurviveClosingFailure() {
        doThrow(new IllegalStateException("database down")).when(settlementService).closeSettledAuctions();
        assertThatCode(job::retrySettlements).doesNotThrowAnyException();
        verify(settlementService).retryDueSteps();
    }

}
