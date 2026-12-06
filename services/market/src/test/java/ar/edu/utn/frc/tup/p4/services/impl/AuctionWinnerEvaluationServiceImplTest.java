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
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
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
 * Unit coverage of the winner evaluation sweep (Task-8418): one bounded batch
 * per tick, each auction on its own, fair keyset passes, a lost race or a
 * failing auction never stopping the others.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Winner evaluation sweep (Task-8418)")
class AuctionWinnerEvaluationServiceImplTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 25, 9, 7);
    private static final int BATCH = 7;

    @Mock private AuctionRepository auctions;
    @Mock private AuctionWinnerEvaluationWriter writer;

    private SimpleMeterRegistry registry;
    private AuctionWinnerEvaluationServiceImpl service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-10-25T09:07:00Z"), ZoneOffset.UTC);
        registry = new SimpleMeterRegistry();
        service = new AuctionWinnerEvaluationServiceImpl(auctions, writer,
                new AuctionWinnerEvaluationMetrics(registry), clock, BATCH);
    }

    @Test
    void sweep_should_selectOneBatchAtTheClockInstant_and_evaluateEachWithItsStoredVersion() {
        AuctionEntity first = awaiting(3L);
        AuctionEntity second = awaiting(0L);
        when(auctions.findAwaitingWinnerEvaluation(NOW, Limit.of(BATCH))).thenReturn(List.of(first, second));
        when(writer.evaluate(ORG_A, first.getId(), 3L)).thenReturn(AuctionWinnerEvaluationWriter.Outcome.EVALUATED);
        when(writer.evaluate(ORG_A, second.getId(), 0L)).thenReturn(AuctionWinnerEvaluationWriter.Outcome.TIE_DRAWN);

        service.evaluateWinners();

        verify(writer).evaluate(ORG_A, first.getId(), 3L);
        verify(writer).evaluate(ORG_A, second.getId(), 0L);
        assertThat(processed("EVALUATED")).isEqualTo(1.0);
        assertThat(processed("TIE_DRAWN")).isEqualTo(1.0);
    }

    @Test
    void sweep_should_resumeAfterTheLastRowOfAFullBatch_and_wrapAround_afterAShortOne() {
        List<AuctionEntity> full = IntStream.range(0, BATCH).mapToObj(i -> awaiting(0L)).toList();
        AuctionEntity last = full.get(BATCH - 1);
        AuctionEntity tail = awaiting(0L);
        when(auctions.findAwaitingWinnerEvaluation(NOW, Limit.of(BATCH))).thenReturn(full);
        when(auctions.findAwaitingWinnerEvaluationAfter(NOW, last.getClosedAt(), last.getId(), Limit.of(BATCH)))
                .thenReturn(List.of(tail));
        when(writer.evaluate(org.mockito.ArgumentMatchers.eq(ORG_A), any(), anyLong())).thenThrow(new IllegalStateException("poisoned"));

        service.evaluateWinners();
        service.evaluateWinners();
        service.evaluateWinners();

        verify(writer).evaluate(ORG_A, tail.getId(), 0L);
        verify(auctions, times(2)).findAwaitingWinnerEvaluation(NOW, Limit.of(BATCH));
        verify(auctions, times(1)).findAwaitingWinnerEvaluationAfter(NOW, last.getClosedAt(), last.getId(),
                Limit.of(BATCH));
        assertThat(processed("FAILED")).isEqualTo(2.0 * BATCH + 1);
    }

    @Test
    void sweep_should_keepThePassStartAsItsBound_while_theClockAdvances() {
        Clock moving = mock(Clock.class);
        LocalDateTime later = NOW.plusMinutes(5);
        when(moving.getZone()).thenReturn(ZoneOffset.UTC);
        when(moving.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC), later.toInstant(ZoneOffset.UTC),
                later.plusMinutes(5).toInstant(ZoneOffset.UTC));
        AuctionWinnerEvaluationServiceImpl passes = new AuctionWinnerEvaluationServiceImpl(auctions, writer,
                new AuctionWinnerEvaluationMetrics(registry), moving, BATCH);
        List<AuctionEntity> full = IntStream.range(0, BATCH).mapToObj(i -> awaiting(0L)).toList();
        AuctionEntity last = full.get(BATCH - 1);
        when(auctions.findAwaitingWinnerEvaluation(any(), any())).thenReturn(full);
        when(auctions.findAwaitingWinnerEvaluationAfter(any(), any(), any(), any())).thenReturn(full);
        when(writer.evaluate(org.mockito.ArgumentMatchers.eq(ORG_A), any(), anyLong())).thenReturn(AuctionWinnerEvaluationWriter.Outcome.SKIPPED);

        passes.evaluateWinners();
        passes.evaluateWinners();

        verify(auctions).findAwaitingWinnerEvaluation(NOW, Limit.of(BATCH));
        verify(auctions).findAwaitingWinnerEvaluationAfter(NOW, last.getClosedAt(), last.getId(), Limit.of(BATCH));
    }

    @Test
    void sweep_should_skipAndContinue_when_aConcurrentRunWonTheOptimisticLock() {
        AuctionEntity lost = awaiting(1L);
        AuctionEntity next = awaiting(2L);
        when(auctions.findAwaitingWinnerEvaluation(NOW, Limit.of(BATCH))).thenReturn(List.of(lost, next));
        when(writer.evaluate(ORG_A, lost.getId(), 1L))
                .thenThrow(new ObjectOptimisticLockingFailureException(AuctionEntity.class, lost.getId()));
        when(writer.evaluate(ORG_A, next.getId(), 2L)).thenReturn(AuctionWinnerEvaluationWriter.Outcome.SKIPPED);

        assertThatCode(service::evaluateWinners).doesNotThrowAnyException();

        verify(writer).evaluate(ORG_A, next.getId(), 2L);
        assertThat(processed("CONFLICT")).isEqualTo(1.0);
        assertThat(processed("SKIPPED")).isEqualTo(1.0);
    }

    @Test
    void sweep_should_countAsSkipped_when_theAuctionHasNoConfirmedBids() {
        AuctionEntity empty = awaiting(0L);
        when(auctions.findAwaitingWinnerEvaluation(NOW, Limit.of(BATCH))).thenReturn(List.of(empty));
        when(writer.evaluate(ORG_A, empty.getId(), 0L)).thenReturn(AuctionWinnerEvaluationWriter.Outcome.NO_CONFIRMED_BIDS);

        assertThatCode(service::evaluateWinners).doesNotThrowAnyException();

        assertThat(processed("SKIPPED")).isEqualTo(1.0);
        assertThat(processed("FAILED")).isZero();
    }

    @Test
    void sweep_should_continueWithTheOthers_when_oneAuctionFails() {
        AuctionEntity failing = awaiting(0L);
        AuctionEntity healthy = awaiting(0L);
        when(auctions.findAwaitingWinnerEvaluation(NOW, Limit.of(BATCH))).thenReturn(List.of(failing, healthy));
        when(writer.evaluate(ORG_A, failing.getId(), 0L)).thenThrow(new IllegalStateException("database hiccup"));
        when(writer.evaluate(ORG_A, healthy.getId(), 0L)).thenReturn(AuctionWinnerEvaluationWriter.Outcome.EVALUATED);

        assertThatCode(service::evaluateWinners).doesNotThrowAnyException();

        verify(writer).evaluate(ORG_A, healthy.getId(), 0L);
        assertThat(processed("FAILED")).isEqualTo(1.0);
        assertThat(processed("EVALUATED")).isEqualTo(1.0);
    }

    @Test
    void constructor_should_reject_when_theBatchSizeIsBelowOne() {
        Clock clock = Clock.systemUTC();
        AuctionWinnerEvaluationMetrics metrics = new AuctionWinnerEvaluationMetrics(registry);

        assertThatThrownBy(() -> new AuctionWinnerEvaluationServiceImpl(auctions, writer, metrics, clock, 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("market.auctions.winner-evaluation.batch-size");
    }

    private double processed(String outcome) {
        return registry.get(AuctionWinnerEvaluationMetrics.PROCESSED_METRIC)
                .tag(AuctionWinnerEvaluationMetrics.OUTCOME_TAG, outcome).counter().count();
    }

    private static AuctionEntity awaiting(long version) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(ORG_A);
        ReflectionTestUtils.setField(auction, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(auction, "version", version);
        ReflectionTestUtils.setField(auction, "closedAt", NOW.minusMinutes(1));
        auction.setStatus(AuctionStatus.EVALUATING_WINNER);
        return auction;
    }
}
