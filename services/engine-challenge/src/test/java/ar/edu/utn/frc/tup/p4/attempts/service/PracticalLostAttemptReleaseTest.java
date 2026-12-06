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
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalAttemptFactReader;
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
 * Issue #581: a practical attempt that Tema 05 no longer holds must not block the challenge and
 * hold the student's life forever. Once its grace period is over, the recovery sweep cancels it
 * through the exceptional closure, once, outside the retry budget; an attempt Tema 05 still holds
 * keeps waiting.
 */
class PracticalLostAttemptReleaseTest {
    private static final UUID ATTEMPT_ID = UUID.fromString("58158158-1581-4581-8581-581581581581");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID CHALLENGE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID COURSE_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final String LIFE_HOLD = "life-hold-581";
    private static final String LOST_DETAIL = "PRACTICAL_ATTEMPT_LOST";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 20, 12, 0);
    private static final LocalDateTime CUTOFF = NOW.minusMinutes(15);
    private static final Clock CLOCK = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);

    private AttemptRepository attempts;
    private AttemptClosureOutbox outbox;
    private ProgressProjectionService progress;
    private PracticalAttemptFactReader facts;
    private AttemptFactTransitions transitions;
    private AttemptExceptionalClosure closures;
    private PracticalAttemptRecovery recovery;

    @BeforeEach
    void setUp() {
        attempts = mock(AttemptRepository.class);
        outbox = mock(AttemptClosureOutbox.class);
        progress = mock(ProgressProjectionService.class);
        facts = mock(PracticalAttemptFactReader.class);
        transitions = mock(AttemptFactTransitions.class);
        closures = new AttemptExceptionalClosure(attempts, outbox, progress, CLOCK);
        recovery = new PracticalAttemptRecovery(attempts, facts, transitions, 25, CLOCK,
                604_800_000L, 1_800_000L);
        recovery.setLostAttemptClosure(closures);
    }

    private static AttemptEntity attempt(AttemptStatus status) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .challengeId(CHALLENGE_ID)
                .courseId(COURSE_ID)
                .status(status)
                .countsTowardBudget(null)
                .lifeHoldId(LIFE_HOLD)
                .startedAt(NOW.minusDays(6))
                .build();
    }

    private void candidates(AttemptEntity... rows) {
        when(attempts.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.PRACTICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                any(Pageable.class)))
                .thenReturn(new SliceImpl<>(List.of(rows)));
    }

    private void lostAndLocked(AttemptEntity row) {
        when(facts.isAttemptMissing(ATTEMPT_ID)).thenReturn(true);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(row));
    }


    @Test
    void cancelsAStartedAttemptAndRecordsTheClosureThatReleasesTheLife() {
        AttemptEntity lost = attempt(AttemptStatus.STARTED);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(lost));

        assertThat(closures.closeLostPracticalAsCancelled(ATTEMPT_ID, CUTOFF)).isTrue();

        assertThat(lost.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(lost.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(lost.getCompletedAt()).isEqualTo(NOW);
        assertThat(lost.getLifeHoldId()).isEqualTo(LIFE_HOLD);
        verify(outbox).saveAbortedClosure(lost, "CANCELLED", (ClosurePerformer) null, LOST_DETAIL);
        verify(outbox).cancelScheduledExpiration(ATTEMPT_ID);
        verify(attempts).save(lost);
        verify(progress).updateOnAttemptClosed(STUDENT_ID, CHALLENGE_ID, COURSE_ID, STUDENT_ID);
    }

    @Test
    void theLostAttemptLeavesTheRetryBudget() {
        AttemptEntity lost = attempt(AttemptStatus.STARTED);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(lost));

        closures.closeLostPracticalAsCancelled(ATTEMPT_ID, CUTOFF);

        assertThat(lost.getCountsTowardBudget()).isFalse();
    }

    @Test
    void anAttemptStartedWithinTheGracePeriodIsNeverClosed() {
        AttemptEntity fresh = attempt(AttemptStatus.STARTED);
        fresh.setStartedAt(CUTOFF);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(fresh));

        assertThat(closures.closeLostPracticalAsCancelled(ATTEMPT_ID, CUTOFF)).isFalse();

        assertThat(fresh.getStatus()).isEqualTo(AttemptStatus.STARTED);
        verifyNoInteractions(outbox, progress);
    }

    @Test
    void anAttemptWithoutAStartIsNeverClosed() {
        AttemptEntity unstarted = attempt(AttemptStatus.STARTED);
        unstarted.setStartedAt(null);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(unstarted));

        assertThat(closures.closeLostPracticalAsCancelled(ATTEMPT_ID, CUTOFF)).isFalse();

        verifyNoInteractions(outbox, progress);
    }

    @Test
    void runsOnlyOnceForTheSameAttempt() {
        AttemptEntity lost = attempt(AttemptStatus.STARTED);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(lost));

        assertThat(closures.closeLostPracticalAsCancelled(ATTEMPT_ID, CUTOFF)).isTrue();
        assertThat(closures.closeLostPracticalAsCancelled(ATTEMPT_ID, CUTOFF)).isFalse();

        verify(outbox, times(1)).saveAbortedClosure(any(), anyString(), any(), anyString());
        verify(attempts, times(1)).save(lost);
    }

    @ParameterizedTest
    @EnumSource(value = AttemptStatus.class, names = "STARTED", mode = EnumSource.Mode.EXCLUDE)
    void neverClosesAnAttemptThatIsNoLongerStarted(AttemptStatus status) {
        AttemptEntity other = attempt(status);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(other));

        assertThat(closures.closeLostPracticalAsCancelled(ATTEMPT_ID, CUTOFF)).isFalse();

        assertThat(other.getStatus()).isEqualTo(status);
        assertThat(other.getCountsTowardBudget()).isNull();
        verifyNoInteractions(outbox, progress);
        verify(attempts, never()).save(any());
    }

    @Test
    void neverClosesAnAttemptWhoseSubmissionIsBeingFinalized() {
        AttemptEntity submitting = attempt(AttemptStatus.STARTED);
        submitting.setFinalizationPending(true);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(submitting));

        assertThat(closures.closeLostPracticalAsCancelled(ATTEMPT_ID, CUTOFF)).isFalse();

        assertThat(submitting.getStatus()).isEqualTo(AttemptStatus.STARTED);
        verifyNoInteractions(outbox, progress);
    }

    @Test
    void anUnknownAttemptIsIgnored() {
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.empty());

        assertThat(closures.closeLostPracticalAsCancelled(ATTEMPT_ID, CUTOFF)).isFalse();

        verifyNoInteractions(outbox, progress);
    }


    @Test
    void closesTheAttemptWhenTema05ReportsItMissing() {
        lostAndLocked(attempt(AttemptStatus.STARTED));

        assertThat(recovery.closeIfLost(ATTEMPT_ID)).isTrue();
    }

    @Test
    void keepsWaitingWhenTema05StillHoldsTheAttempt() {
        when(facts.isAttemptMissing(ATTEMPT_ID)).thenReturn(false);

        assertThat(recovery.closeIfLost(ATTEMPT_ID)).isFalse();

        verify(attempts, never()).findByIdForUpdate(any());
        verifyNoInteractions(outbox);
    }

    @Test
    void theDefaultGraceKeepsAJustStartedAttemptOpen() {
        AttemptEntity fresh = attempt(AttemptStatus.STARTED);
        fresh.setStartedAt(NOW.minusMinutes(5));
        lostAndLocked(fresh);

        assertThat(recovery.closeIfLost(ATTEMPT_ID)).isFalse();

        assertThat(fresh.getStatus()).isEqualTo(AttemptStatus.STARTED);
    }

    @Test
    void aShorterConfiguredGraceClosesItSooner() {
        AttemptEntity fresh = attempt(AttemptStatus.STARTED);
        fresh.setStartedAt(NOW.minusMinutes(5));
        lostAndLocked(fresh);
        recovery.setLostAttemptGrace(60_000L);

        assertThat(recovery.closeIfLost(ATTEMPT_ID)).isTrue();
    }

    @Test
    void withoutTheClosureCompositionItNeverReadsNorCloses() {
        PracticalAttemptRecovery slice = new PracticalAttemptRecovery(attempts, facts, transitions, 25);

        assertThat(slice.closeIfLost(ATTEMPT_ID)).isFalse();

        verify(facts, never()).isAttemptMissing(any());
    }

    @Test
    void theDefaultReaderNeverReportsAnAttemptAsMissing() {
        PracticalAttemptFactReader plain = new PracticalAttemptFactReader() {
            @Override
            public Instant submittedAt(UUID attemptId) {
                return Instant.EPOCH;
            }

            @Override
            public Optional<Instant> findSubmission(UUID attemptId) {
                return Optional.empty();
            }

            @Override
            public Optional<CorrectionFact> findCorrection(UUID attemptId) {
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
        lostAndLocked(lost);

        recovery.reconcile();

        assertThat(lost.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(lost.getClosureReason()).isEqualTo("CANCELLED");
        verify(outbox).saveAbortedClosure(lost, "CANCELLED", (ClosurePerformer) null, LOST_DETAIL);
        verify(facts, never()).findCorrection(any());
        verifyNoInteractions(transitions);
    }

    @Test
    void anOpenAttemptWithoutSubmissionKeepsWaiting() {
        AttemptEntity open = attempt(AttemptStatus.STARTED);
        candidates(open);
        when(facts.findSubmission(ATTEMPT_ID)).thenReturn(Optional.empty());
        when(facts.isAttemptMissing(ATTEMPT_ID)).thenReturn(false);

        recovery.reconcile();

        assertThat(open.getStatus()).isEqualTo(AttemptStatus.STARTED);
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
    void aFailedMissingReadLeavesTheAttemptForTheNextSweep() {
        AttemptEntity started = attempt(AttemptStatus.STARTED);
        candidates(started);
        when(facts.findSubmission(ATTEMPT_ID)).thenReturn(Optional.empty());
        when(facts.isAttemptMissing(ATTEMPT_ID)).thenThrow(new IllegalStateException("Tema 05 down"));

        recovery.reconcile();

        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
        verifyNoInteractions(outbox);
    }
}
