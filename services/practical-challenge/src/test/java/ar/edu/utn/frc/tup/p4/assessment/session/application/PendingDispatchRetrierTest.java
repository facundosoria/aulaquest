package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeadlineFreezeProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PendingDispatchRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PendingDispatchRepository.PendingDispatch;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineEvaluationDispatcher.Outcome.ABANDONED;
import static ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineEvaluationDispatcher.Outcome.ACKNOWLEDGED;
import static ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineEvaluationDispatcher.Outcome.RETRY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** SES-015, GIT-014: the retry of the unacknowledged evaluations is bounded and never blocks on one attempt. */
class PendingDispatchRetrierTest {

    private static final Instant FROZEN_AT = Instant.parse("2026-10-09T11:59:00Z");
    private static final Instant NOW = Instant.parse("2026-10-09T12:00:00Z");
    private static final Duration MAX_DISPATCH_AGE = Duration.ofHours(1);

    private final PendingDispatchRepository pending = mock(PendingDispatchRepository.class);
    private final DeadlineEvaluationDispatcher dispatcher = mock(DeadlineEvaluationDispatcher.class);
    private final SessionMetrics metrics = mock(SessionMetrics.class);

    private PendingDispatchRetrier retrier(int batchSize, int maxBatches) {
        return new PendingDispatchRetrier(pending, dispatcher,
                new DeadlineFreezeProperties(Duration.ofSeconds(10), Duration.ofSeconds(30), batchSize, maxBatches,
                        MAX_DISPATCH_AGE),
                metrics);
    }

    private static PendingDispatch pendingOf(String id, String sha) {
        return new PendingDispatch() {
            @Override
            public String getId() {
                return id;
            }

            @Override
            public String getSubmittedSha() {
                return sha;
            }

            @Override
            public Instant getFrozenAt() {
                return FROZEN_AT;
            }
        };
    }

    @Test
    void nothingPendingDispatchesNothing() {
        when(pending.findPending(any(), any(), any(Pageable.class))).thenReturn(List.of());

        assertThat(retrier(50, 20).retryPending(NOW)).isZero();
        verify(dispatcher, never()).dispatch(any(), any(), any());
    }

    @Test
    void aPendingAttemptIsDispatchedAgainAtItsStoredCommitAndFreezeInstant() {
        when(pending.findPending(eq(""), any(), any(Pageable.class))).thenReturn(List.of(pendingOf("a1", "sha-1")));
        when(pending.findPending(eq("a1"), any(), any(Pageable.class))).thenReturn(List.of());
        when(dispatcher.dispatch("a1", "sha-1", FROZEN_AT)).thenReturn(ACKNOWLEDGED);

        assertThat(retrier(50, 20).retryPending(NOW)).isEqualTo(1);

        verify(dispatcher).dispatch("a1", "sha-1", FROZEN_AT);
    }

    @Test
    void aFailingRetryNeverBlocksTheOtherPendingAttempts() {
        when(pending.findPending(eq(""), any(), any(Pageable.class)))
                .thenReturn(List.of(pendingOf("a1", "s1"), pendingOf("a2", "s2"), pendingOf("a3", "s3")));
        when(pending.findPending(eq("a3"), any(), any(Pageable.class))).thenReturn(List.of());
        when(dispatcher.dispatch(eq("a1"), any(), any())).thenReturn(RETRY);
        when(dispatcher.dispatch(eq("a2"), any(), any())).thenThrow(new IllegalStateException("boom"));
        when(dispatcher.dispatch(eq("a3"), any(), any())).thenReturn(ACKNOWLEDGED);

        assertThat(retrier(50, 20).retryPending(NOW)).isEqualTo(1);

        verify(dispatcher).dispatch(eq("a3"), any(), any());
        verify(metrics, times(2)).sweepFailed("deadline-dispatch-retry");
    }

    @Test
    void anAttemptTheDispatcherAbandonsIsNotReportedAsStillPending() {
        when(pending.findPending(eq(""), any(), any(Pageable.class))).thenReturn(List.of(pendingOf("a1", "sha-1")));
        when(pending.findPending(eq("a1"), any(), any(Pageable.class))).thenReturn(List.of());
        when(dispatcher.dispatch("a1", "sha-1", FROZEN_AT)).thenReturn(ABANDONED);

        assertThat(retrier(50, 20).retryPending(NOW)).isZero();

        // The dispatcher already cleared the intent: no later run retries it, and the log and the
        // counter have to say so instead of promising another attempt.
        verify(metrics).sweepFailed("deadline-dispatch-abandoned");
        verify(metrics, never()).sweepFailed("deadline-dispatch-retry");
    }

    @Test
    void anAttemptTheDispatcherLeavesPendingIsCountedAsRetriedAndNotAsAbandoned() {
        when(pending.findPending(eq(""), any(), any(Pageable.class))).thenReturn(List.of(pendingOf("a1", "sha-1")));
        when(pending.findPending(eq("a1"), any(), any(Pageable.class))).thenReturn(List.of());
        when(dispatcher.dispatch("a1", "sha-1", FROZEN_AT)).thenReturn(RETRY);

        assertThat(retrier(50, 20).retryPending(NOW)).isZero();

        verify(metrics).sweepFailed("deadline-dispatch-retry");
        verify(metrics, never()).sweepFailed("deadline-dispatch-abandoned");
    }

    @Test
    void theBacklogIsWalkedInBatchesThatAdvanceTheCursorAndRespectTheBatchLimit() {
        when(pending.findPending(eq(""), any(), any(Pageable.class))).thenReturn(List.of(pendingOf("a1", "s1")));
        when(pending.findPending(eq("a1"), any(), any(Pageable.class))).thenReturn(List.of(pendingOf("a2", "s2")));
        when(dispatcher.dispatch(any(), any(), any())).thenReturn(ACKNOWLEDGED);

        assertThat(retrier(1, 2).retryPending(NOW)).isEqualTo(2);

        verify(pending, times(2)).findPending(any(), any(), any(Pageable.class));
    }

    @Test
    void theWalkAsksTheQueryOnlyForTheIntentsStillInsideTheRetryWindow() {
        when(pending.findPending(any(), any(), any(Pageable.class))).thenReturn(List.of());

        retrier(7, 3).retryPending(NOW);

        verify(pending).findPending(eq(""), eq(NOW.minus(MAX_DISPATCH_AGE)), eq(Pageable.ofSize(7)));
    }
}
