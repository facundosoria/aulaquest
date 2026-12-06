package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineFreezeService.Outcome;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeadlineFreezeProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.OverdueAttemptRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.OverdueAttemptRepository.OverdueAttempt;
import ar.edu.utn.frc.tup.p4.support.MutableClock;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** SES-016: the sweep walks the backlog in batches, survives a failing attempt and respects the lock. */
class DeadlineFreezeSweeperTest {

    private static final Instant NOW = Instant.parse("2026-10-09T12:00:00Z");

    private final DeadlineFreezeService freezes = mock(DeadlineFreezeService.class);
    private final OverdueAttemptRepository overdue = mock(OverdueAttemptRepository.class);
    private final PendingDispatchRetrier retrier = mock(PendingDispatchRetrier.class);
    private final SessionMetrics metrics = mock(SessionMetrics.class);
    private final MutableClock clock = new MutableClock(NOW);
    private final DeadlineSweepLock lock = work -> {
        work.run();
        return true;
    };

    private DeadlineFreezeSweeper sweeper(DeadlineSweepLock sweepLock, int batchSize, int maxBatches) {
        return new DeadlineFreezeSweeper(freezes, overdue, retrier, sweepLock,
                new DeadlineFreezeProperties(Duration.ofSeconds(10), Duration.ofSeconds(30), batchSize, maxBatches,
                        Duration.ofHours(1)),
                clock, metrics);
    }

    private static OverdueAttempt due(String id, Instant deadline) {
        return new OverdueAttempt() {
            @Override
            public String getId() {
                return id;
            }

            @Override
            public Instant getDeadline() {
                return deadline;
            }
        };
    }

    @Test
    void nothingOverdueFreezesNothing() {
        when(overdue.findOverdue(any(), any(), any(), any(Pageable.class))).thenReturn(List.of());

        assertThat(sweeper(lock, 50, 20).sweep()).isZero();
        verify(freezes, never()).freezeIfDue(any(), any());
    }

    @Test
    void anOverdueAttemptIsFrozenAtTheCurrentInstant() {
        Instant deadline = NOW.minusSeconds(5);
        when(overdue.findOverdue(eq(NOW), eq(Instant.EPOCH), eq(""), any(Pageable.class)))
                .thenReturn(List.of(due("a1", deadline)));
        when(overdue.findOverdue(eq(NOW), eq(deadline), eq("a1"), any(Pageable.class))).thenReturn(List.of());
        when(freezes.freezeIfDue("a1", NOW)).thenReturn(Outcome.FROZEN);

        assertThat(sweeper(lock, 50, 20).sweep()).isEqualTo(1);
    }

    @Test
    void anAttemptAlreadyFrozenByAConcurrentRunIsNotCounted() {
        Instant deadline = NOW.minusSeconds(5);
        when(overdue.findOverdue(eq(NOW), eq(Instant.EPOCH), eq(""), any(Pageable.class)))
                .thenReturn(List.of(due("a1", deadline)));
        when(overdue.findOverdue(eq(NOW), eq(deadline), eq("a1"), any(Pageable.class))).thenReturn(List.of());
        when(freezes.freezeIfDue("a1", NOW)).thenReturn(Outcome.ALREADY_FROZEN);

        assertThat(sweeper(lock, 50, 20).sweep()).isZero();
    }

    @Test
    void aFailureOnOneAttemptNeverBlocksTheOthers() {
        Instant deadline = NOW.minusSeconds(5);
        when(overdue.findOverdue(eq(NOW), eq(Instant.EPOCH), eq(""), any(Pageable.class)))
                .thenReturn(List.of(due("a1", deadline), due("a2", deadline), due("a3", deadline)));
        when(overdue.findOverdue(eq(NOW), eq(deadline), eq("a3"), any(Pageable.class))).thenReturn(List.of());
        when(freezes.freezeIfDue("a1", NOW)).thenReturn(Outcome.FROZEN);
        when(freezes.freezeIfDue("a2", NOW)).thenThrow(new IllegalStateException("boom"));
        when(freezes.freezeIfDue("a3", NOW)).thenReturn(Outcome.FROZEN);

        assertThat(sweeper(lock, 50, 20).sweep()).isEqualTo(2);

        verify(metrics).sweepFailed("deadline-freeze");
    }

    @Test
    void anAttemptWhoseHeadCouldNotBeReadIsCountedAsAFailureAndNotFrozen() {
        Instant deadline = NOW.minusSeconds(5);
        when(overdue.findOverdue(eq(NOW), eq(Instant.EPOCH), eq(""), any(Pageable.class)))
                .thenReturn(List.of(due("a1", deadline)));
        when(overdue.findOverdue(eq(NOW), eq(deadline), eq("a1"), any(Pageable.class))).thenReturn(List.of());
        when(freezes.freezeIfDue("a1", NOW)).thenReturn(Outcome.HEAD_UNAVAILABLE);

        assertThat(sweeper(lock, 50, 20).sweep()).isZero();

        verify(metrics).sweepFailed("deadline-freeze");
    }

    @Test
    void theBacklogIsWalkedInBatchesThatAdvanceTheCursor() {
        Instant first = NOW.minusSeconds(30);
        Instant second = NOW.minusSeconds(20);
        when(overdue.findOverdue(eq(NOW), eq(Instant.EPOCH), eq(""), any(Pageable.class)))
                .thenReturn(List.of(due("a1", first), due("a2", first)));
        when(overdue.findOverdue(eq(NOW), eq(first), eq("a2"), any(Pageable.class)))
                .thenReturn(List.of(due("a3", second)));
        when(overdue.findOverdue(eq(NOW), eq(second), eq("a3"), any(Pageable.class))).thenReturn(List.of());
        when(freezes.freezeIfDue(any(), eq(NOW))).thenReturn(Outcome.FROZEN);

        assertThat(sweeper(lock, 2, 20).sweep()).isEqualTo(3);

        verify(freezes, times(3)).freezeIfDue(any(), eq(NOW));
    }

    @Test
    void aRunStopsAtItsBatchLimitAndLeavesTheRestForTheNextRun() {
        Instant deadline = NOW.minusSeconds(30);
        when(overdue.findOverdue(eq(NOW), eq(Instant.EPOCH), eq(""), any(Pageable.class)))
                .thenReturn(List.of(due("a1", deadline)));
        when(overdue.findOverdue(eq(NOW), eq(deadline), eq("a1"), any(Pageable.class)))
                .thenReturn(List.of(due("a2", deadline)));
        when(freezes.freezeIfDue(any(), eq(NOW))).thenReturn(Outcome.FROZEN);

        assertThat(sweeper(lock, 1, 2).sweep()).isEqualTo(2);

        verify(overdue, times(2)).findOverdue(any(), any(), any(), any(Pageable.class));
    }

    @Test
    void theBatchSizeIsPassedToTheQuery() {
        when(overdue.findOverdue(any(), any(), any(), any(Pageable.class))).thenReturn(List.of());

        sweeper(lock, 7, 3).sweep();

        verify(overdue).findOverdue(eq(NOW), eq(Instant.EPOCH), eq(""), eq(Pageable.ofSize(7)));
    }

    @Test
    void aRunHeldByAnotherInstanceDoesNothing() {
        DeadlineSweepLock held = work -> false;

        sweeper(held, 50, 20).sweepDeadlines();

        verify(overdue, never()).findOverdue(any(), any(), any(), any(Pageable.class));
    }

    @Test
    void aFailureOfTheSweepItselfIsCountedAndNeverEscapesTheScheduler() {
        when(overdue.findOverdue(any(), any(), any(), any(Pageable.class))).thenThrow(new IllegalStateException("db"));

        sweeper(lock, 50, 20).sweepDeadlines();

        verify(metrics).sweepFailed("deadline-freeze");
    }

    @Test
    void thePendingEvaluationsAreRetriedBeforeTheOverdueAttemptsAreFrozen() {
        Instant deadline = NOW.minusSeconds(5);
        when(overdue.findOverdue(eq(NOW), eq(Instant.EPOCH), eq(""), any(Pageable.class)))
                .thenReturn(List.of(due("a1", deadline)));
        when(overdue.findOverdue(eq(NOW), eq(deadline), eq("a1"), any(Pageable.class))).thenReturn(List.of());
        when(freezes.freezeIfDue("a1", NOW)).thenReturn(Outcome.FROZEN);

        sweeper(lock, 50, 20).sweep();

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(retrier, freezes);
        order.verify(retrier).retryPending(NOW);
        order.verify(freezes).freezeIfDue("a1", NOW);
    }
}
