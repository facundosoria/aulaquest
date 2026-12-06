package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Failure isolation and keyset progress of the persistent retry sweep. */
class AuctionSettlementRetryServiceImplTest {
    private final AuctionSettlementStepRepository steps = mock(AuctionSettlementStepRepository.class);
    private final AuctionRepository auctions = mock(AuctionRepository.class);
    private final AuctionSettlementRetryWriter writer = mock(AuctionSettlementRetryWriter.class);
    private final AuctionSettlementCloser closer = mock(AuctionSettlementCloser.class);
    private final AuctionSettlementRetryMetrics metrics = new AuctionSettlementRetryMetrics(new SimpleMeterRegistry());

    private AuctionSettlementRetryServiceImpl service(int batch) {
        return new AuctionSettlementRetryServiceImpl(steps, auctions, writer, closer, metrics, Clock.systemUTC(), batch,
                mock(AuctionAiCreditsReservation.class));
    }

    @Test
    void constructor_shouldRejectNonPositiveBatchSize() {
        assertThatThrownBy(() -> service(0)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void retry_shouldContinuePastFailedAndContendedSteps() {
        AuctionSettlementStepEntity one = mock(AuctionSettlementStepEntity.class);
        AuctionSettlementStepEntity two = mock(AuctionSettlementStepEntity.class);
        AuctionSettlementStepEntity three = mock(AuctionSettlementStepEntity.class);
        when(one.getId()).thenReturn(1L);
        when(two.getId()).thenReturn(2L);
        when(three.getId()).thenReturn(3L);
        for (AuctionSettlementStepEntity step : List.of(one, two, three)) {
            when(step.getStepType()).thenReturn(AuctionSettlementStepType.LEDGER_CONFIRM);
            when(step.getOrganizationId()).thenReturn(TestOrganizations.ORG_A);
        }
        when(steps.findDueByStatuses(eq(java.util.EnumSet.of(AuctionSettlementStepType.LEDGER_CONFIRM)), any(), any(), any()))
                .thenReturn(List.of(one, two, three));
        when(writer.retry(TestOrganizations.ORG_A, 1L)).thenThrow(new IllegalStateException("temporary storage failure"));
        when(writer.retry(TestOrganizations.ORG_A, 2L)).thenThrow(new OptimisticLockingFailureException("another sweep"));
        when(writer.retry(TestOrganizations.ORG_A, 3L)).thenReturn(AuctionSettlementRetryMetrics.RetryOutcome.RETRIED);
        assertThatCode(() -> service(10).retryDueSteps()).doesNotThrowAnyException();
        verify(writer).retry(TestOrganizations.ORG_A, 3L);
    }

    @Test
    void retry_shouldPageAfterFullBatch() {
        AuctionSettlementStepEntity step = mock(AuctionSettlementStepEntity.class);
        LocalDateTime due = LocalDateTime.now().minusMinutes(10);
        when(step.getId()).thenReturn(1L);
        when(step.getNextAttemptAt()).thenReturn(due);
        when(step.getStepType()).thenReturn(AuctionSettlementStepType.LEDGER_CONFIRM);
        when(step.getOrganizationId()).thenReturn(TestOrganizations.ORG_A);
        when(steps.findDueByStatuses(eq(java.util.EnumSet.of(AuctionSettlementStepType.LEDGER_CONFIRM)), any(), any(), any()))
                .thenReturn(List.of(step));
        when(writer.retry(TestOrganizations.ORG_A, 1L)).thenReturn(AuctionSettlementRetryMetrics.RetryOutcome.SKIPPED);
        service(1).retryDueSteps();
        verify(steps).findDueAfterByStatuses(eq(java.util.EnumSet.of(AuctionSettlementStepType.LEDGER_CONFIRM)), any(), any(),
                eq(due), eq(1L), any());
    }

    @Test
    void closing_shouldContinueAfterContentionAndFailure() {
        UUID one = UUID.randomUUID();
        UUID two = UUID.randomUUID();
        UUID three = UUID.randomUUID();
        when(auctions.findIdsByStatus(eq(AuctionStatus.RELEASING_LOSERS), any()))
                .thenReturn(List.of(one, two, three));
        when(closer.closeIfSettled(one)).thenThrow(new OptimisticLockingFailureException("another closer"));
        when(closer.closeIfSettled(two)).thenThrow(new IllegalStateException("temporary storage failure"));
        when(closer.closeIfSettled(three)).thenReturn(AuctionSettlementRetryMetrics.ClosureOutcome.CLOSED);
        assertThatCode(() -> service(10).closeSettledAuctions()).doesNotThrowAnyException();
        verify(closer).closeIfSettled(three);
    }

    @Test
    void closing_shouldReachAResolvedAuctionBehindAFullBatchOfUnresolvedOnes() {
        UUID one = UUID.randomUUID();
        UUID two = UUID.randomUUID();
        UUID resolved = UUID.randomUUID();
        when(auctions.findIdsByStatus(eq(AuctionStatus.RELEASING_LOSERS), any())).thenReturn(List.of(one, two));
        when(auctions.findIdsByStatusAfter(eq(AuctionStatus.RELEASING_LOSERS), eq(two), any()))
                .thenReturn(List.of(resolved));
        when(closer.closeIfSettled(one)).thenReturn(AuctionSettlementRetryMetrics.ClosureOutcome.NOT_READY);
        when(closer.closeIfSettled(two)).thenReturn(AuctionSettlementRetryMetrics.ClosureOutcome.NOT_READY);
        when(closer.closeIfSettled(resolved)).thenReturn(AuctionSettlementRetryMetrics.ClosureOutcome.CLOSED);
        AuctionSettlementRetryServiceImpl service = service(2);

        service.closeSettledAuctions();
        service.closeSettledAuctions();

        verify(closer).closeIfSettled(resolved);
    }

    @Test
    void closing_shouldStartANewPassAfterAShortBatch() {
        UUID one = UUID.randomUUID();
        when(auctions.findIdsByStatus(eq(AuctionStatus.RELEASING_LOSERS), any())).thenReturn(List.of(one));
        when(closer.closeIfSettled(one)).thenReturn(AuctionSettlementRetryMetrics.ClosureOutcome.NOT_READY);
        AuctionSettlementRetryServiceImpl service = service(2);

        service.closeSettledAuctions();
        service.closeSettledAuctions();

        verify(closer, org.mockito.Mockito.times(2)).closeIfSettled(one);
        verify(auctions, org.mockito.Mockito.never()).findIdsByStatusAfter(any(), any(), any());
    }
}
