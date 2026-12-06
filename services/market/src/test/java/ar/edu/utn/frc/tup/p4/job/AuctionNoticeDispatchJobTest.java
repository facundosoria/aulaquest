package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionNoticeDispatchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;

/**
 * Unit coverage for {@link AuctionNoticeDispatchJob} (Task-11471): each tick
 * dispatches the pending openings, then announces the terminal auctions, and
 * swallows runtime exceptions so the next tick is the retry.
 */
@ExtendWith(MockitoExtension.class)
class AuctionNoticeDispatchJobTest {

    @Mock
    private AuctionNoticeDispatchService dispatchService;

    private AuctionNoticeDispatchJob job;

    @BeforeEach
    void setUp() {
        job = new AuctionNoticeDispatchJob(dispatchService);
    }

    @Test
    @DisplayName("tick dispatches pending notices and then sweeps terminal auctions")
    void tick_shouldRunBothSweepsInOrder() {
        job.dispatchNotices();

        InOrder order = inOrder(dispatchService);
        order.verify(dispatchService).dispatchPendingNotices();
        order.verify(dispatchService).announceTerminalAuctions();
    }

    @Test
    @DisplayName("tick swallows an exception raised by the dispatch service")
    void tick_shouldSwallowException_whenServiceThrows() {
        doThrow(new IllegalStateException("database down")).when(dispatchService).dispatchPendingNotices();

        assertThatCode(job::dispatchNotices).doesNotThrowAnyException();

        verify(dispatchService).dispatchPendingNotices();
    }
}
