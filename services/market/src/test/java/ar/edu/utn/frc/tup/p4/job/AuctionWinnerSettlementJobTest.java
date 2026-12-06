package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionWinnerSettlementService;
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
 * Unit coverage for {@link AuctionWinnerSettlementJob} (US #8397, Task #8418): the scheduled
 * entry point delegates one sweep per tick to {@link AuctionWinnerSettlementService}
 * and swallows runtime exceptions, so the next tick is the retry.
 */
@ExtendWith(MockitoExtension.class)
class AuctionWinnerSettlementJobTest {

    @Mock
    private AuctionWinnerSettlementService settlementService;

    private AuctionWinnerSettlementJob job;

    @BeforeEach
    void setUp() {
        job = new AuctionWinnerSettlementJob(settlementService);
    }

    @Test
    @DisplayName("tick delegates one settlement sweep to the service")
    void tick_shouldDelegateToService() {
        job.startWinnerSettlements();

        verify(settlementService, times(1)).startSettlements();
    }

    @Test
    @DisplayName("tick swallows an exception raised by the winner settlement service")
    void tick_shouldSwallowException_whenServiceThrows() {
        doThrow(new IllegalStateException("database down")).when(settlementService).startSettlements();

        assertThatCode(job::startWinnerSettlements).doesNotThrowAnyException();

        verify(settlementService, times(1)).startSettlements();
    }
}
