package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionHoldReleaseObservationEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserReleaseMetrics.DispatchOutcome;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Limit;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link AuctionLoserReleaseServiceImpl} (US #8397, Task
 * #8419): every due step is dispatched on its own, no failure escapes the
 * sweep, and each outcome is counted.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AuctionLoserReleaseServiceImpl")
class AuctionLoserReleaseServiceImplTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 22, 12, 0);

    /** Both per-losing-bid step types, swept together (release and charge). */
    private static final java.util.Set<AuctionSettlementStepType> LOSER_STEPS =
            java.util.EnumSet.of(AuctionSettlementStepType.LOSER_RELEASE, AuctionSettlementStepType.LOSER_CHARGE);

    @Mock
    private AuctionSettlementStepRepository steps;
    @Mock
    private AuctionLoserReleaseWriter writer;

    private SimpleMeterRegistry registry;
    private AuctionLoserReleaseServiceImpl service;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        service = new AuctionLoserReleaseServiceImpl(steps, writer, new AuctionLoserReleaseMetrics(registry),
                Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC), 3);
    }

    private AuctionSettlementStepEntity step(long id) {
        AuctionSettlementStepEntity step = mock(AuctionSettlementStepEntity.class);
        when(step.getId()).thenReturn(id);
        org.mockito.Mockito.lenient().when(step.getOrganizationId()).thenReturn(ORG_A);
        return step;
    }

    private double count(DispatchOutcome outcome) {
        return registry.get(AuctionLoserReleaseMetrics.DISPATCHED_METRIC)
                .tag(AuctionLoserReleaseMetrics.OUTCOME_TAG, outcome.name()).counter().count();
    }

    @Test
    @DisplayName("dispatchDueReleases: asks for the due sendable releases with the batch size and dispatches each")
    void dispatchDueReleases_shouldDispatchEveryDueStep() {
        List<AuctionSettlementStepEntity> due = List.of(step(1L), step(2L));
        when(steps.findDueByStatuses(eq(LOSER_STEPS),
                eq(List.of(AuctionSettlementStepStatus.PENDING, AuctionSettlementStepStatus.IN_FLIGHT,
                        AuctionSettlementStepStatus.FAILED)), eq(NOW),
                eq(Limit.of(3)))).thenReturn(due);
        when(writer.dispatch(ORG_A, 1L)).thenReturn(DispatchOutcome.DISPATCHED);
        when(writer.dispatch(ORG_A, 2L)).thenReturn(DispatchOutcome.NO_HOLD);

        service.dispatchDueReleases();

        assertThat(count(DispatchOutcome.DISPATCHED)).isEqualTo(1);
        assertThat(count(DispatchOutcome.NO_HOLD)).isEqualTo(1);
    }

    @Test
    @DisplayName("dispatchDueReleases: a failure or a lost race on one step never stops the others")
    void dispatchDueReleases_shouldContinue_whenOneStepFails() {
        List<AuctionSettlementStepEntity> due = List.of(step(1L), step(2L), step(3L));
        when(steps.findDueByStatuses(any(), any(Collection.class), any(), any())).thenReturn(due);
        when(writer.dispatch(ORG_A, 1L)).thenThrow(new IllegalStateException("outbox down"));
        when(writer.dispatch(ORG_A, 2L)).thenThrow(new OptimisticLockingFailureException("answered meanwhile"));
        when(writer.dispatch(ORG_A, 3L)).thenReturn(DispatchOutcome.DISPATCHED);

        service.dispatchDueReleases();

        verify(writer).dispatch(ORG_A, 3L);
        assertThat(count(DispatchOutcome.FAILED)).isEqualTo(1);
        assertThat(count(DispatchOutcome.CONFLICT)).isEqualTo(1);
        assertThat(count(DispatchOutcome.DISPATCHED)).isEqualTo(1);
    }

    @Test
    @DisplayName("dispatchDueReleases: a full batch that keeps failing does not starve later steps; a short batch ends the pass")
    void dispatchDueReleases_shouldAdvanceByKeyset_whenFullBatchKeepsFailing() {
        AuctionSettlementStepEntity s3 = dueStep(3L, NOW.minusMinutes(3));
        List<AuctionSettlementStepEntity> first = List.of(step(1L), step(2L), s3);
        List<AuctionSettlementStepEntity> second = List.of(step(4L));
        when(steps.findDueByStatuses(any(), any(Collection.class), any(), any())).thenReturn(first, first);
        when(steps.findDueAfterByStatuses(any(), any(Collection.class), any(), any(), any(), any()))
                .thenReturn(second);
        when(writer.dispatch(any(), anyLong())).thenThrow(new IllegalStateException("outbox down"));

        service.dispatchDueReleases();
        service.dispatchDueReleases();
        service.dispatchDueReleases();

        verify(steps).findDueAfterByStatuses(eq(LOSER_STEPS),
                eq(List.of(AuctionSettlementStepStatus.PENDING, AuctionSettlementStepStatus.IN_FLIGHT,
                        AuctionSettlementStepStatus.FAILED)), eq(NOW),
                eq(NOW.minusMinutes(3)), eq(3L), eq(Limit.of(3)));
        verify(writer).dispatch(ORG_A, 4L);
        verify(steps, times(2)).findDueByStatuses(any(), any(Collection.class), any(), any());
    }

    private AuctionSettlementStepEntity dueStep(long id, LocalDateTime nextAttemptAt) {
        AuctionSettlementStepEntity step = step(id);
        when(step.getNextAttemptAt()).thenReturn(nextAttemptAt);
        return step;
    }

    @Test
    @DisplayName("dispatchDueReleases: nothing due dispatches nothing")
    void dispatchDueReleases_shouldDoNothing_whenNothingIsDue() {
        when(steps.findDueByStatuses(any(), any(Collection.class), any(), any())).thenReturn(List.of());

        service.dispatchDueReleases();

        verify(writer, never()).dispatch(any(), any());
    }

    @Test
    @DisplayName("constructor: a batch size below one is rejected at startup")
    void constructor_shouldReject_whenBatchSizeIsBelowOne() {
        AuctionLoserReleaseMetrics metrics = new AuctionLoserReleaseMetrics(registry);
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);

        assertThatThrownBy(() -> new AuctionLoserReleaseServiceImpl(steps, writer, metrics, clock, 0))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("batch-size");
    }

    @Test
    @DisplayName("dispatchDueReleases: failed BID_ALREADY_RELEASED steps with an expiry are confirmed, not dispatched")
    void dispatchDueReleases_shouldConfirmStepsFailedByAnExpiry() {
        List<AuctionSettlementStepEntity> expired = List.of(step(7L));
        when(steps.findFailedByExpiredHold(eq(AuctionSettlementStepType.LOSER_RELEASE),
                eq(AuctionSettlementStepStatus.FAILED), eq(AuctionLoserReleaseWriter.ALREADY_RELEASED_ERROR),
                eq(AuctionHoldReleaseObservationEntity.EXPIRED_REASON), eq(Limit.of(3))))
                .thenReturn(expired);
        when(writer.confirmExpired(ORG_A, 7L)).thenReturn(DispatchOutcome.RELEASED_BY_ACCOUNTING);

        service.dispatchDueReleases();

        verify(writer).confirmExpired(ORG_A, 7L);
        verify(writer, never()).dispatch(any(), anyLong());
        assertThat(count(DispatchOutcome.RELEASED_BY_ACCOUNTING)).isEqualTo(1);
    }

    @Test
    @DisplayName("dispatchDueReleases: a failure confirming an expired step never stops the sweep")
    void dispatchDueReleases_shouldGoOn_whenExpiryConfirmationFails() {
        List<AuctionSettlementStepEntity> expired = List.of(step(7L));
        List<AuctionSettlementStepEntity> due = List.of(step(1L));
        when(steps.findFailedByExpiredHold(any(), any(), any(), any(), any())).thenReturn(expired);
        when(writer.confirmExpired(ORG_A, 7L)).thenThrow(new IllegalStateException("db down"));
        when(steps.findDueByStatuses(any(), any(Collection.class), any(), any())).thenReturn(due);
        when(writer.dispatch(ORG_A, 1L)).thenReturn(DispatchOutcome.DISPATCHED);

        service.dispatchDueReleases();

        verify(writer).dispatch(ORG_A, 1L);
        assertThat(count(DispatchOutcome.FAILED)).isEqualTo(1);
    }
}
