package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerSettlementMetrics.StartOutcome;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit coverage of the winner settlement sweep (US #8397, Task #8418): one
 * bounded batch per tick, each auction on its own, fair keyset passes, a lost
 * race or a failing auction never stopping the others.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Winner settlement sweep (Task-8418)")
class AuctionWinnerSettlementServiceImplTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 25, 9, 7);
    private static final int BATCH = 7;

    @Mock private AuctionRepository auctions;
    @Mock private AuctionWinnerSettlementWriter writer;

    private SimpleMeterRegistry registry;
    private AuctionWinnerSettlementServiceImpl service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-10-25T09:07:00Z"), ZoneOffset.UTC);
        registry = new SimpleMeterRegistry();
        service = new AuctionWinnerSettlementServiceImpl(auctions, writer,
                new AuctionWinnerSettlementMetrics(registry), clock, BATCH, mock(AuctionAiCreditsReservation.class));
    }

    @Test
    void sweep_should_selectOneBatchAtTheClockInstant_and_startEachWithItsStoredVersion() {
        AuctionEntity first = awaiting(3L);
        AuctionEntity second = awaiting(0L);
        when(auctions.findAwaitingSettlementStart(NOW, Limit.of(BATCH))).thenReturn(List.of(first, second));
        when(writer.start(TestOrganizations.ORG_A, first.getId(), 3L)).thenReturn(StartOutcome.STARTED);
        when(writer.start(TestOrganizations.ORG_A, second.getId(), 0L)).thenReturn(StartOutcome.WINNER_HOLD_UNAVAILABLE);

        service.startSettlements();

        verify(writer).start(TestOrganizations.ORG_A, first.getId(), 3L);
        verify(writer).start(TestOrganizations.ORG_A, second.getId(), 0L);
        assertThat(started("STARTED")).isEqualTo(1.0);
        assertThat(started("WINNER_HOLD_UNAVAILABLE")).isEqualTo(1.0);
    }

    @Test
    void sweep_should_resumeAfterTheLastRowOfAFullBatch_and_wrapAround_afterAShortOne() {
        List<AuctionEntity> full = IntStream.range(0, BATCH).mapToObj(i -> awaiting(0L)).toList();
        AuctionEntity last = full.get(BATCH - 1);
        AuctionEntity tail = awaiting(0L);
        when(auctions.findAwaitingSettlementStart(NOW, Limit.of(BATCH))).thenReturn(full);
        when(auctions.findAwaitingSettlementStartAfter(NOW, last.getClosedAt(), last.getId(), Limit.of(BATCH)))
                .thenReturn(List.of(tail));
        when(writer.start(eq(TestOrganizations.ORG_A), any(), anyLong())).thenThrow(new IllegalStateException("poisoned"));

        service.startSettlements();
        service.startSettlements();
        service.startSettlements();

        verify(writer).start(TestOrganizations.ORG_A, tail.getId(), 0L);
        verify(auctions, times(2)).findAwaitingSettlementStart(NOW, Limit.of(BATCH));
        verify(auctions, times(1)).findAwaitingSettlementStartAfter(NOW, last.getClosedAt(), last.getId(),
                Limit.of(BATCH));
        assertThat(started("FAILED")).isEqualTo(2.0 * BATCH + 1);
    }

    @Test
    void sweep_should_keepThePassStartAsItsBound_while_theClockAdvances() {
        Clock moving = mock(Clock.class);
        LocalDateTime later = NOW.plusMinutes(5);
        when(moving.getZone()).thenReturn(ZoneOffset.UTC);
        when(moving.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC), later.toInstant(ZoneOffset.UTC),
                later.plusMinutes(5).toInstant(ZoneOffset.UTC));
        AuctionWinnerSettlementServiceImpl passes = new AuctionWinnerSettlementServiceImpl(auctions, writer,
                new AuctionWinnerSettlementMetrics(registry), moving, BATCH, mock(AuctionAiCreditsReservation.class));
        List<AuctionEntity> full = IntStream.range(0, BATCH).mapToObj(i -> awaiting(0L)).toList();
        AuctionEntity last = full.get(BATCH - 1);
        when(auctions.findAwaitingSettlementStart(any(), any())).thenReturn(full);
        when(auctions.findAwaitingSettlementStartAfter(any(), any(), any(), any())).thenReturn(full);
        when(writer.start(eq(TestOrganizations.ORG_A), any(), anyLong())).thenReturn(StartOutcome.SKIPPED);

        passes.startSettlements();
        passes.startSettlements();

        verify(auctions).findAwaitingSettlementStart(NOW, Limit.of(BATCH));
        verify(auctions).findAwaitingSettlementStartAfter(NOW, last.getClosedAt(), last.getId(), Limit.of(BATCH));
    }

    @Test
    void sweep_should_skipAndContinue_when_aConcurrentRunWonTheOptimisticLock() {
        AuctionEntity lost = awaiting(1L);
        AuctionEntity next = awaiting(2L);
        when(auctions.findAwaitingSettlementStart(NOW, Limit.of(BATCH))).thenReturn(List.of(lost, next));
        when(writer.start(TestOrganizations.ORG_A, lost.getId(), 1L))
                .thenThrow(new ObjectOptimisticLockingFailureException(AuctionEntity.class, lost.getId()));
        when(writer.start(TestOrganizations.ORG_A, next.getId(), 2L)).thenReturn(StartOutcome.SKIPPED);

        assertThatCode(service::startSettlements).doesNotThrowAnyException();

        verify(writer).start(TestOrganizations.ORG_A, next.getId(), 2L);
        assertThat(started("CONFLICT")).isEqualTo(1.0);
        assertThat(started("SKIPPED")).isEqualTo(1.0);
    }

    @Test
    void sweep_should_continueWithTheOthers_when_oneAuctionFails() {
        AuctionEntity failing = awaiting(0L);
        AuctionEntity healthy = awaiting(0L);
        when(auctions.findAwaitingSettlementStart(NOW, Limit.of(BATCH))).thenReturn(List.of(failing, healthy));
        when(writer.start(TestOrganizations.ORG_A, failing.getId(), 0L)).thenThrow(new IllegalStateException("database hiccup"));
        when(writer.start(TestOrganizations.ORG_A, healthy.getId(), 0L)).thenReturn(StartOutcome.STARTED);

        assertThatCode(service::startSettlements).doesNotThrowAnyException();

        verify(writer).start(TestOrganizations.ORG_A, healthy.getId(), 0L);
        assertThat(started("FAILED")).isEqualTo(1.0);
        assertThat(started("STARTED")).isEqualTo(1.0);
    }

    @Test
    void constructor_should_reject_when_theBatchSizeIsBelowOne() {
        Clock clock = Clock.systemUTC();
        AuctionWinnerSettlementMetrics metrics = new AuctionWinnerSettlementMetrics(registry);

        assertThatThrownBy(() -> new AuctionWinnerSettlementServiceImpl(auctions, writer, metrics, clock, 0,
                mock(AuctionAiCreditsReservation.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("market.auctions.settlement.batch-size");
    }

    private double started(String outcome) {
        return registry.get(AuctionWinnerSettlementMetrics.STARTED_METRIC)
                .tag(AuctionWinnerSettlementMetrics.OUTCOME_TAG, outcome).counter().count();
    }

    private static AuctionEntity awaiting(long version) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        ReflectionTestUtils.setField(auction, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(auction, "version", version);
        ReflectionTestUtils.setField(auction, "closedAt", NOW.minusMinutes(1));
        auction.setStatus(AuctionStatus.EVALUATING_WINNER);
        return auction;
    }
}
