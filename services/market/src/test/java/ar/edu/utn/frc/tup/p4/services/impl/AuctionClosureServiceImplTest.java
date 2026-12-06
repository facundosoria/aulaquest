package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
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
import java.time.Duration;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit coverage of the closing sweep (Task-8417): one bounded batch of
 * expired open auctions per tick, each closed on its own, a losing
 * concurrent run or a failing auction never stopping the others.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Expired auction closing sweep (Task-8417)")
class AuctionClosureServiceImplTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 25, 9, 7);
    private static final int BATCH = 7;

    @Mock private AuctionRepository auctions;
    @Mock private AuctionClosureWriter writer;

    private SimpleMeterRegistry registry;
    private AuctionClosureServiceImpl service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-10-25T09:07:00Z"), ZoneOffset.UTC);
        registry = new SimpleMeterRegistry();
        service = new AuctionClosureServiceImpl(auctions, writer, new AuctionClosureMetrics(registry), clock, BATCH);
    }

    @Test
    void sweep_should_selectOneBatchAtTheClockInstant_and_closeEachWithItsStoredVersion() {
        AuctionEntity first = expired(3L);
        AuctionEntity second = expired(0L);
        when(auctions.findExpiredOpen(NOW, Limit.of(BATCH))).thenReturn(List.of(first, second));
        when(writer.close(first.getId(), 3L)).thenReturn(closure(AuctionClosureWriter.Outcome.DESERTED));
        when(writer.close(second.getId(), 0L)).thenReturn(closure(AuctionClosureWriter.Outcome.EVALUATING_WINNER));

        service.closeExpiredAuctions();

        verify(writer).close(first.getId(), 3L);
        verify(writer).close(second.getId(), 0L);
        assertThat(processed(AuctionClosureMetrics.Result.DESERTED)).isEqualTo(1.0);
        assertThat(processed(AuctionClosureMetrics.Result.EVALUATING_WINNER)).isEqualTo(1.0);
    }

    @Test
    void sweep_should_resumeAfterTheLastRowOfAFullBatch_and_wrapAround_afterAShortOne() {
        List<AuctionEntity> full = IntStream.range(0, BATCH).mapToObj(i -> expired(0L)).toList();
        AuctionEntity last = full.get(BATCH - 1);
        AuctionEntity tail = expired(0L);
        when(auctions.findExpiredOpen(NOW, Limit.of(BATCH))).thenReturn(full);
        when(auctions.findExpiredOpenAfter(NOW, last.getEndsAt(), last.getId(), Limit.of(BATCH)))
                .thenReturn(List.of(tail));
        when(writer.close(any(), anyLong()))
                .thenThrow(new IllegalStateException("poisoned"));

        service.closeExpiredAuctions();
        service.closeExpiredAuctions();
        service.closeExpiredAuctions();

        verify(writer).close(tail.getId(), 0L);
        verify(auctions, times(2)).findExpiredOpen(NOW, Limit.of(BATCH));
        verify(auctions, times(1)).findExpiredOpenAfter(NOW, last.getEndsAt(), last.getId(), Limit.of(BATCH));
        assertThat(processed(AuctionClosureMetrics.Result.FAILED)).isEqualTo(2.0 * BATCH + 1);
    }

    @Test
    void sweep_should_wrapAround_when_theRowsAfterAFullBatchAreEmpty() {
        List<AuctionEntity> full = IntStream.range(0, BATCH).mapToObj(i -> expired(0L)).toList();
        AuctionEntity last = full.get(BATCH - 1);
        when(auctions.findExpiredOpen(NOW, Limit.of(BATCH))).thenReturn(full);
        when(auctions.findExpiredOpenAfter(NOW, last.getEndsAt(), last.getId(), Limit.of(BATCH)))
                .thenReturn(List.of());
        when(writer.close(any(), anyLong())).thenReturn(closure(AuctionClosureWriter.Outcome.SKIPPED));

        service.closeExpiredAuctions();
        service.closeExpiredAuctions();
        service.closeExpiredAuctions();

        verify(auctions, times(2)).findExpiredOpen(NOW, Limit.of(BATCH));
        verify(auctions, times(1)).findExpiredOpenAfter(NOW, last.getEndsAt(), last.getId(), Limit.of(BATCH));
    }

    @Test
    void sweep_should_keepThePassStartAsItsBound_while_theClockAdvances() {
        Clock moving = mock(Clock.class);
        LocalDateTime later = NOW.plusMinutes(5);
        when(moving.getZone()).thenReturn(ZoneOffset.UTC);
        when(moving.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC), later.toInstant(ZoneOffset.UTC),
                later.plusMinutes(5).toInstant(ZoneOffset.UTC));
        AuctionClosureServiceImpl passes = new AuctionClosureServiceImpl(auctions, writer,
                new AuctionClosureMetrics(registry), moving, BATCH);
        List<AuctionEntity> full = IntStream.range(0, BATCH).mapToObj(i -> expired(0L)).toList();
        AuctionEntity last = full.get(BATCH - 1);
        when(auctions.findExpiredOpen(any(), any())).thenReturn(full);
        when(auctions.findExpiredOpenAfter(any(), any(), any(), any())).thenReturn(full);
        when(writer.close(any(), anyLong())).thenReturn(closure(AuctionClosureWriter.Outcome.SKIPPED));

        passes.closeExpiredAuctions();
        passes.closeExpiredAuctions();

        verify(auctions).findExpiredOpen(NOW, Limit.of(BATCH));
        verify(auctions).findExpiredOpenAfter(NOW, last.getEndsAt(), last.getId(), Limit.of(BATCH));
    }

    @Test
    void sweep_should_skipAndContinue_when_aConcurrentRunWonTheOptimisticLock() {
        AuctionEntity lost = expired(1L);
        AuctionEntity next = expired(2L);
        when(auctions.findExpiredOpen(NOW, Limit.of(BATCH))).thenReturn(List.of(lost, next));
        when(writer.close(lost.getId(), 1L))
                .thenThrow(new ObjectOptimisticLockingFailureException(AuctionEntity.class, lost.getId()));
        when(writer.close(next.getId(), 2L)).thenReturn(closure(AuctionClosureWriter.Outcome.SKIPPED));

        assertThatCode(service::closeExpiredAuctions).doesNotThrowAnyException();

        verify(writer).close(next.getId(), 2L);
        assertThat(processed(AuctionClosureMetrics.Result.CONFLICT)).isEqualTo(1.0);
        assertThat(processed(AuctionClosureMetrics.Result.SKIPPED)).isEqualTo(1.0);
    }

    @Test
    void sweep_should_continueWithTheOthers_when_oneAuctionFails() {
        AuctionEntity failing = expired(0L);
        AuctionEntity healthy = expired(0L);
        when(auctions.findExpiredOpen(NOW, Limit.of(BATCH))).thenReturn(List.of(failing, healthy));
        when(writer.close(failing.getId(), 0L)).thenThrow(new IllegalStateException("database hiccup"));
        when(writer.close(healthy.getId(), 0L)).thenReturn(closure(AuctionClosureWriter.Outcome.DESERTED));

        assertThatCode(service::closeExpiredAuctions).doesNotThrowAnyException();

        verify(writer).close(healthy.getId(), 0L);
        assertThat(processed(AuctionClosureMetrics.Result.FAILED)).isEqualTo(1.0);
        assertThat(processed(AuctionClosureMetrics.Result.DESERTED)).isEqualTo(1.0);
    }

    @Test
    void constructor_should_reject_when_theBatchSizeIsBelowOne() {
        Clock clock = Clock.systemUTC();

        assertThatThrownBy(() -> new AuctionClosureServiceImpl(auctions, writer,
                new AuctionClosureMetrics(registry), clock, 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("market.auctions.closure.batch-size");
    }

    private double processed(AuctionClosureMetrics.Result result) {
        return registry.get(AuctionClosureMetrics.PROCESSED_METRIC)
                .tag(AuctionClosureMetrics.OUTCOME_TAG, result.name()).counter().count();
    }

    private static AuctionClosureWriter.Closure closure(AuctionClosureWriter.Outcome outcome) {
        return new AuctionClosureWriter.Closure(outcome, Duration.ofSeconds(1));
    }

    private static AuctionEntity expired(long version) {
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(auction, "version", version);
        auction.setStatus(AuctionStatus.OPEN);
        auction.setEndsAt(NOW.minusMinutes(1));
        return auction;
    }
}
