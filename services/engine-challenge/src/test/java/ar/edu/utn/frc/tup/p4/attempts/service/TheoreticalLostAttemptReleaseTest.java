package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.SliceImpl;

/**
 * Issue #512: a theoretical attempt that Tema 04 no longer holds must stop holding the student's
 * life. The recovery sweep cancels it through the exceptional closure, once, and a pending attempt
 * (no submission yet) keeps waiting.
 */
class TheoreticalLostAttemptReleaseTest {
    private static final UUID ATTEMPT_ID = UUID.fromString("51251251-2512-4512-8512-512512512512");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID CHALLENGE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID COURSE_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final String LIFE_HOLD = "life-hold-512";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 6, 12, 0);
    private static final Clock CLOCK = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);

    private AttemptRepository attempts;
    private AttemptClosureOutbox outbox;
    private ProgressProjectionService progress;
    private TheoreticalAttemptFactReader facts;
    private AttemptFactTransitions transitions;
    private AttemptExceptionalClosure closures;
    private TheoreticalAttemptRecovery recovery;

    @BeforeEach
    void setUp() {
        attempts = mock(AttemptRepository.class);
        outbox = mock(AttemptClosureOutbox.class);
        progress = mock(ProgressProjectionService.class);
        facts = mock(TheoreticalAttemptFactReader.class);
        transitions = mock(AttemptFactTransitions.class);
        closures = new AttemptExceptionalClosure(attempts, outbox, progress, CLOCK);
        recovery = new TheoreticalAttemptRecovery(attempts, facts, transitions, 25, CLOCK,
                2_592_000_000L, 1_800_000L);
        recovery.setLostAttemptClosure(closures);
    }

    private static AttemptEntity attempt(AttemptStatus status) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .challengeId(CHALLENGE_ID)
                .courseId(COURSE_ID)
                .status(status)
                .countsTowardBudget(Boolean.TRUE)
                .lifeHoldId(LIFE_HOLD)
                .startedAt(NOW.minusDays(2))
                .build();
    }

    private void candidates(AttemptEntity... rows) {
        when(attempts.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.THEORETICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                any(Pageable.class)))
                .thenReturn(new SliceImpl<>(List.of(rows)));
    }


    @Test
    void cancelsAStartedAttemptAndRecordsTheClosureThatReleasesTheLife() {
        AttemptEntity lost = attempt(AttemptStatus.STARTED);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(lost));

        assertThat(closures.closeLostTheoreticalAsCancelled(ATTEMPT_ID)).isTrue();

        assertThat(lost.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(lost.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(lost.getCompletedAt()).isEqualTo(NOW);
        assertThat(lost.getUpdatedAt()).isEqualTo(NOW);
        verify(outbox).saveAbortedClosure(lost, "CANCELLED", (ClosurePerformer) null, "THEORY_ATTEMPT_NOT_FOUND");
        verify(outbox).cancelScheduledExpiration(ATTEMPT_ID);
        verify(attempts).save(lost);
        verify(progress).updateOnAttemptClosed(STUDENT_ID, CHALLENGE_ID, COURSE_ID, STUDENT_ID);
    }

    @Test
    void leavesTheRetryBudgetMarkerUntouched() {
        AttemptEntity lost = attempt(AttemptStatus.STARTED);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(lost));

        closures.closeLostTheoreticalAsCancelled(ATTEMPT_ID);

        assertThat(lost.getCountsTowardBudget()).isTrue();
    }

    @Test
    void keepsTheLifeHoldSoTheClosureEventCanReleaseIt() {
        AttemptEntity lost = attempt(AttemptStatus.STARTED);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(lost));

        closures.closeLostTheoreticalAsCancelled(ATTEMPT_ID);

        assertThat(lost.getLifeHoldId()).isEqualTo(LIFE_HOLD);
    }

    @Test
    void clearsThePendingFlagsOfTheClosedAttempt() {
        AttemptEntity lost = attempt(AttemptStatus.STARTED);
        lost.setAiEvaluationPending(true);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(lost));

        closures.closeLostTheoreticalAsCancelled(ATTEMPT_ID);

        assertThat(lost.getAiEvaluationPending()).isFalse();
        assertThat(lost.getFinalizationPending()).isFalse();
    }

    @Test
    void runsOnlyOnceForTheSameAttempt() {
        AttemptEntity lost = attempt(AttemptStatus.STARTED);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(lost));

        assertThat(closures.closeLostTheoreticalAsCancelled(ATTEMPT_ID)).isTrue();
        assertThat(closures.closeLostTheoreticalAsCancelled(ATTEMPT_ID)).isFalse();

        verify(outbox, times(1)).saveAbortedClosure(any(), anyString(), any(), anyString());
        verify(attempts, times(1)).save(lost);
    }

    @ParameterizedTest
    @EnumSource(value = AttemptStatus.class, names = "STARTED", mode = EnumSource.Mode.EXCLUDE)
    void neverClosesAnAttemptThatIsNoLongerStarted(AttemptStatus status) {
        AttemptEntity other = attempt(status);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(other));

        assertThat(closures.closeLostTheoreticalAsCancelled(ATTEMPT_ID)).isFalse();

        assertThat(other.getStatus()).isEqualTo(status);
        verifyNoInteractions(outbox, progress);
        verify(attempts, never()).save(any());
    }

    @Test
    void neverClosesAnAttemptWhoseSubmissionIsBeingFinalized() {
        AttemptEntity submitting = attempt(AttemptStatus.STARTED);
        submitting.setFinalizationPending(true);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(submitting));

        assertThat(closures.closeLostTheoreticalAsCancelled(ATTEMPT_ID)).isFalse();

        assertThat(submitting.getStatus()).isEqualTo(AttemptStatus.STARTED);
        verifyNoInteractions(outbox, progress);
    }

    @Test
    void anUnknownAttemptIsIgnored() {
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.empty());

        assertThat(closures.closeLostTheoreticalAsCancelled(ATTEMPT_ID)).isFalse();

        verifyNoInteractions(outbox, progress);
    }


    @Test
    void closesTheAttemptWhenTema04ReportsItMissing() {
        when(facts.isAttemptMissing(ATTEMPT_ID)).thenReturn(true);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt(AttemptStatus.STARTED)));

        assertThat(recovery.closeIfLost(ATTEMPT_ID)).isTrue();
    }

    @Test
    void keepsWaitingWhenTema04StillHoldsTheAttempt() {
        when(facts.isAttemptMissing(ATTEMPT_ID)).thenReturn(false);

        assertThat(recovery.closeIfLost(ATTEMPT_ID)).isFalse();

        verify(attempts, never()).findByIdForUpdate(any());
        verifyNoInteractions(outbox);
    }

    @Test
    void withoutTheClosureCompositionItNeverReadsNorCloses() {
        TheoreticalAttemptRecovery slice = new TheoreticalAttemptRecovery(attempts, facts, transitions, 25);

        assertThat(slice.closeIfLost(ATTEMPT_ID)).isFalse();

        verify(facts, never()).isAttemptMissing(any());
    }

    @Test
    void reportsFalseWhenTheAttemptWasClosedMeanwhile() {
        when(facts.isAttemptMissing(ATTEMPT_ID)).thenReturn(true);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt(AttemptStatus.FAILED)));

        assertThat(recovery.closeIfLost(ATTEMPT_ID)).isFalse();
    }

    @Test
    void theDefaultReaderNeverReportsAnAttemptAsMissing() {
        TheoreticalAttemptFactReader plain = new TheoreticalAttemptFactReader() {
            @Override
            public Optional<Instant> findSubmission(UUID attemptId) {
                return Optional.empty();
            }

            @Override
            public Optional<CorrectionFact> findCorrection(
                    UUID attemptId) {
                return Optional.empty();
            }
        };

        assertThat(plain.isAttemptMissing(ATTEMPT_ID)).isFalse();
    }


    @Test
    void aLostStartedAttemptIsCancelledByTheSweep() {
        AttemptEntity lost = attempt(AttemptStatus.STARTED);
        candidates(lost);
        when(facts.findSubmission(ATTEMPT_ID)).thenReturn(Optional.empty());
        when(facts.isAttemptMissing(ATTEMPT_ID)).thenReturn(true);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(lost));

        recovery.reconcile();

        assertThat(lost.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(lost.getClosureReason()).isEqualTo("CANCELLED");
        verify(outbox).saveAbortedClosure(lost, "CANCELLED", (ClosurePerformer) null, "THEORY_ATTEMPT_NOT_FOUND");
    }

    @Test
    void aClosedLostAttemptIsNotReadForACorrection() {
        AttemptEntity lost = attempt(AttemptStatus.STARTED);
        candidates(lost);
        when(facts.findSubmission(ATTEMPT_ID)).thenReturn(Optional.empty());
        when(facts.isAttemptMissing(ATTEMPT_ID)).thenReturn(true);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(lost));

        recovery.reconcile();

        verify(facts, never()).findCorrection(any());
        verifyNoInteractions(transitions);
    }

    @Test
    void aPendingAttemptWithoutSubmissionKeepsWaiting() {
        AttemptEntity pending = attempt(AttemptStatus.STARTED);
        candidates(pending);
        when(facts.findSubmission(ATTEMPT_ID)).thenReturn(Optional.empty());
        when(facts.isAttemptMissing(ATTEMPT_ID)).thenReturn(false);

        recovery.reconcile();

        assertThat(pending.getStatus()).isEqualTo(AttemptStatus.STARTED);
        verifyNoInteractions(outbox, transitions);
    }

    @Test
    void aSubmittedAttemptIsNeverAskedWhetherItIsLost() {
        AttemptEntity submitted = attempt(AttemptStatus.SUBMITTED);
        submitted.setSubmittedAt(NOW.minusDays(1));
        candidates(submitted);
        when(facts.findCorrection(ATTEMPT_ID)).thenReturn(Optional.empty());

        recovery.reconcile();

        verify(facts, never()).isAttemptMissing(any());
        assertThat(submitted.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
    }

    @Test
    void anAttemptWaitingForItsFinalizationIsNeverAskedWhetherItIsLost() {
        AttemptEntity finalizing = attempt(AttemptStatus.STARTED);
        finalizing.setFinalizationPending(true);
        candidates(finalizing);
        when(facts.findSubmission(ATTEMPT_ID)).thenReturn(Optional.empty());

        recovery.reconcile();

        verify(facts, never()).isAttemptMissing(any());
        verifyNoInteractions(outbox);
    }

    @Test
    void aSubmittedAttemptFoundByTheSweepIsFinalizedInsteadOfCancelled() {
        AttemptEntity started = attempt(AttemptStatus.STARTED);
        candidates(started);
        Instant submittedAt = Instant.parse("2026-11-05T10:00:00Z");
        when(facts.findSubmission(ATTEMPT_ID)).thenReturn(Optional.of(submittedAt));
        when(facts.findCorrection(ATTEMPT_ID)).thenReturn(Optional.empty());

        recovery.reconcile();

        verify(transitions).applyFinalization(any(), eq(ATTEMPT_ID), eq(submittedAt), eq(ChallengeType.THEORETICAL));
        verify(facts, never()).isAttemptMissing(any());
        verifyNoInteractions(outbox);
    }

    @Test
    void aFailedMissingReadLeavesTheAttemptForTheNextSweep() {
        AttemptEntity started = attempt(AttemptStatus.STARTED);
        candidates(started);
        when(facts.findSubmission(ATTEMPT_ID)).thenReturn(Optional.empty());
        when(facts.isAttemptMissing(ATTEMPT_ID)).thenThrow(new IllegalStateException("Tema 04 down"));

        recovery.reconcile();

        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
        verifyNoInteractions(outbox);
    }

    @Test
    void oneLostAttemptDoesNotStopTheOthersInTheSamePage() {
        UUID otherId = UUID.fromString("77777777-7777-7777-7777-777777777777");
        AttemptEntity lost = attempt(AttemptStatus.STARTED);
        AttemptEntity pending = attempt(AttemptStatus.STARTED);
        pending.setId(otherId);
        candidates(lost, pending);
        when(facts.findSubmission(any())).thenReturn(Optional.empty());
        when(facts.isAttemptMissing(ATTEMPT_ID)).thenReturn(true);
        when(facts.isAttemptMissing(otherId)).thenReturn(false);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(lost));

        recovery.reconcile();

        assertThat(lost.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(pending.getStatus()).isEqualTo(AttemptStatus.STARTED);
        verify(facts).isAttemptMissing(otherId);
    }
}
