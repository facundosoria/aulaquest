package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureCause;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalAttemptEventReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Checks exceptional closure outcomes independently of the PostgreSQL race scenarios. */
class AttemptExceptionalClosureTest {
    private static final UUID ATTEMPT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID CHALLENGE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID COURSE_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 7, 12, 0);

    private final AttemptRepository attempts = mock(AttemptRepository.class);
    private final AttemptClosureOutbox outbox = mock(AttemptClosureOutbox.class);
    private final ProgressProjectionService progress = mock(ProgressProjectionService.class);
    private final PracticalAttemptEventReceiptRepository receipts =
            mock(PracticalAttemptEventReceiptRepository.class);
    private final AttemptCompletionService completion = mock(AttemptCompletionService.class);
    private final AttemptExceptionalClosure closures = new AttemptExceptionalClosure(
            attempts, outbox, progress, Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));

    @BeforeEach
    void wireDeferredCorrectionSupport() {
        closures.setDeferredCorrectionSupport(new DeferredCorrectionRetention(attempts, completion, receipts));
    }

    @Test
    void staleTimeoutDefersAnAmbiguousSynchronousRemoteOperation() {
        AttemptEntity pending = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID).status(AttemptStatus.PROVISIONING).createdAt(NOW.minusHours(3))
                .reservationRequestedAt(NOW.minusHours(2)).build();
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(pending));
        assertThat(closures.closeStaleProvisioningAsCancelled(ATTEMPT_ID, NOW.minusHours(1), "TIMEOUT")).isFalse();
        assertThat(pending.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        verifyNoInteractions(outbox, progress);
    }

    @Test
    void expirationReportsOnlyARealTransition() {
        AttemptEntity attempt = submittedAttempt();
        attempt.setSubmittedAt(NOW.minusHours(1));
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        assertThat(closures.closeCorrectionAsExpired(ATTEMPT_ID, LocalDateTime.MAX)).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(attempt.getClosureReason()).isEqualTo("EXPIRED");
        assertThat(attempt.getCompletedAt()).isEqualTo(NOW);

        assertThat(closures.closeCorrectionAsExpired(ATTEMPT_ID, LocalDateTime.MAX)).isFalse();
        verify(outbox).saveAbortedClosure(attempt, "EXPIRED", ClosureCause.CORRECTION_DEADLINE);
        verify(attempts).save(attempt);
    }

    @Test
    void activeTimeLimitClosureCarriesItsSpecificCause() {
        AttemptEntity attempt = submittedAttempt();
        attempt.setStatus(AttemptStatus.STARTED);
        attempt.setExpiresAt(NOW.minusMinutes(1));
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        assertThat(closures.closeActiveAsExpired(ATTEMPT_ID)).isTrue();

        verify(outbox).saveAbortedClosure(attempt, "EXPIRED", ClosureCause.TIME_LIMIT_CLOSE);
    }

    @Test
    void overdueCorrectionClosureCarriesItsSpecificCause() {
        AttemptEntity attempt = submittedAttempt();
        attempt.setSubmittedAt(NOW.minusHours(1));
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        assertThat(closures.closeCorrectionAsExpired(ATTEMPT_ID, NOW)).isTrue();

        verify(outbox).saveAbortedClosure(attempt, "EXPIRED", ClosureCause.CORRECTION_DEADLINE);
    }

    @Test
    void cancellationAndAbandonmentKeepTheirDistinctClosureReasons() {
        AttemptEntity cancelled = submittedAttempt();
        AttemptEntity abandoned = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .challengeId(CHALLENGE_ID)
                .courseId(COURSE_ID)
                .status(AttemptStatus.STARTED)
                .isLate(true)
                .updatedAt(NOW.minusDays(3))
                .build();
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(cancelled));
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(abandoned));
        ClosurePerformer performer = ClosurePerformer.staff(STUDENT_ID, false);

        closures.closeAsCancelled(ATTEMPT_ID, "Professor decision", performer);
        closures.closeAsAbandoned(ATTEMPT_ID, NOW.minusDays(1));

        assertThat(cancelled.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(abandoned.getClosureReason()).isEqualTo("ABANDONED");
        // A staff annulment returns the attempt to the student: it stops consuming the budget and
        // stays marked as staff-cancelled, so it is not reported as a technical compensation.
        assertThat(cancelled.getCountsTowardBudget()).isFalse();
        assertThat(cancelled.getStaffAnnulled()).isTrue();
        assertThat(abandoned.getCountsTowardBudget()).isNull();
        assertThat(abandoned.getStaffAnnulled()).isFalse();
        verify(outbox).saveAbortedClosure(cancelled, "CANCELLED", performer, "Professor decision");
        verify(outbox).saveAbortedClosure(abandoned, "ABANDONED");
    }

    @Test
    void abandonmentRecheckLeavesAttemptsThatResumedOrAreNotLate() {
        LocalDateTime cutoff = NOW.minusDays(1);
        AttemptEntity resumed = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .status(AttemptStatus.STARTED)
                .isLate(true)
                .updatedAt(NOW.minusMinutes(5))
                .build();
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(resumed));

        assertThat(closures.closeAsAbandoned(ATTEMPT_ID, cutoff)).isFalse();

        resumed.setUpdatedAt(NOW.minusDays(3));
        resumed.setIsLate(false);
        assertThat(closures.closeAsAbandoned(ATTEMPT_ID, cutoff)).isFalse();

        resumed.setIsLate(true);
        resumed.setStatus(AttemptStatus.SUBMITTED);
        assertThat(closures.closeAsAbandoned(ATTEMPT_ID, cutoff)).isFalse();

        verifyNoInteractions(outbox, progress);
    }

    @Test
    void staleProvisioningClosureRechecksTheCutoffAndThePendingMarker() {
        LocalDateTime cutoff = NOW.minusHours(1);
        AttemptEntity stale = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .challengeId(CHALLENGE_ID)
                .courseId(COURSE_ID)
                .status(AttemptStatus.PROVISIONING)
                .createdAt(NOW.minusHours(2))
                .build();
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(stale));

        assertThat(closures.closeStaleProvisioningAsCancelled(ATTEMPT_ID, cutoff, "SYNC_PROVISIONING_TIMEOUT"))
                .isTrue();
        assertThat(stale.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(stale.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(stale.getFinalizationPending()).isFalse();
        assertThat(stale.getCountsTowardBudget()).isFalse();
        verify(outbox).saveAbortedClosure(stale, "CANCELLED", null, "SYNC_PROVISIONING_TIMEOUT");

        AttemptEntity fresh = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .status(AttemptStatus.PROVISIONING)
                .createdAt(NOW.minusMinutes(10))
                .build();
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(fresh));
        assertThat(closures.closeStaleProvisioningAsCancelled(ATTEMPT_ID, cutoff, "SYNC_PROVISIONING_TIMEOUT"))
                .isFalse();

        AttemptEntity asynchronous = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .status(AttemptStatus.PROVISIONING)
                .createdAt(NOW.minusHours(2))
                .countsTowardBudget(false)
                .build();
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(asynchronous));
        assertThat(closures.closeStaleProvisioningAsCancelled(ATTEMPT_ID, cutoff, "SYNC_PROVISIONING_TIMEOUT"))
                .isFalse();

        AttemptEntity activated = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .status(AttemptStatus.STARTED)
                .createdAt(NOW.minusHours(2))
                .build();
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(activated));
        assertThat(closures.closeStaleProvisioningAsCancelled(ATTEMPT_ID, cutoff, "SYNC_PROVISIONING_TIMEOUT"))
                .isFalse();

        assertThat(fresh.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(asynchronous.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(activated.getStatus()).isEqualTo(AttemptStatus.STARTED);
    }

    @Test
    void provisioningCancellationAcceptsSynchronousRowsAndClearsFinalizationPending() {
        AttemptEntity pending = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .status(AttemptStatus.PROVISIONING)
                .finalizationPending(true)
                .build();
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(pending));
        // A synchronous row carries null, which the budget count treats as consumed.
        assertThat(pending.getCountsTowardBudget()).isNull();

        assertThat(closures.closeProvisioningAsCancelled(ATTEMPT_ID, "ATTEMPT_DEADLINE_PASSED_BEFORE_ACTIVATION"))
                .isTrue();
        assertThat(pending.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(pending.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(pending.getFinalizationPending()).isFalse();
        // An attempt that never started must not consume the student's retry budget.
        assertThat(pending.getCountsTowardBudget()).isFalse();
        verify(outbox).saveAbortedClosure(
                pending, "CANCELLED", null, "ATTEMPT_DEADLINE_PASSED_BEFORE_ACTIVATION");
    }

    @Test
    void provisioningCancellationDefersWhenReservationNeedsReconciliation() {
        AttemptEntity pending = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .status(AttemptStatus.PROVISIONING)
                .reservationConfirmedAt(NOW)
                .releaseReconciliationRequired(true)
                .build();
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(pending));

        assertThat(closures.closeProvisioningAsCancelled(ATTEMPT_ID, "abort")).isFalse();
        assertThat(pending.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        verifyNoInteractions(outbox, progress);
    }

    @Test
    void missingAndAlreadyTerminalAttemptsCreateNoClosure() {
        AttemptEntity terminal = submittedAttempt();
        terminal.setStatus(AttemptStatus.COMPLETED);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.empty(), Optional.of(terminal));
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(terminal));

        assertThat(closures.closeCorrectionAsExpired(ATTEMPT_ID, LocalDateTime.MAX)).isFalse();
        closures.closeAsCancelled(ATTEMPT_ID, "Too late", ClosurePerformer.staff(STUDENT_ID, false));
        assertThat(closures.closeAsAbandoned(ATTEMPT_ID, NOW)).isFalse();

        assertThat(terminal.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        verifyNoInteractions(outbox, progress);
    }

    @Test
    void closePendingManualAsExpiredClosesWhenCutoffExceeded() {
        AttemptEntity pending = submittedAttempt();
        pending.setStatus(AttemptStatus.PENDING_MANUAL);
        pending.setSubmittedAt(NOW.minusDays(10));
        pending.setUpdatedAt(NOW.minusDays(8));

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(pending));

        boolean closed = closures.closePendingManualAsExpired(ATTEMPT_ID, NOW.minusDays(7));

        assertThat(closed).isTrue();
        assertThat(pending.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(pending.getClosureReason()).isEqualTo("EXPIRED");
        verify(outbox).saveAbortedClosure(pending, "EXPIRED", ClosureCause.CORRECTION_DEADLINE);
        verify(attempts).save(pending);
    }

    @Test
    void closePendingManualAsExpiredReturnsFalseWhenNotPendingManual() {
        AttemptEntity submitted = submittedAttempt();
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(submitted));

        boolean closed = closures.closePendingManualAsExpired(ATTEMPT_ID, NOW.minusDays(7));

        assertThat(closed).isFalse();
    }

    @Test
    void closePendingManualAsExpiredReturnsFalseWhenReferenceAfterCutoff() {
        AttemptEntity pending = submittedAttempt();
        pending.setStatus(AttemptStatus.PENDING_MANUAL);
        pending.setUpdatedAt(NOW.minusDays(2));

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(pending));

        boolean closed = closures.closePendingManualAsExpired(ATTEMPT_ID, NOW.minusDays(7));

        assertThat(closed).isFalse();
    }

    @Test
    void closeCorrectionAsExpiredRetainsTheGradeOfADeferredCorrection() {
        AttemptEntity attempt = submittedAttempt();
        attempt.setSubmittedAt(NOW.minusDays(10));
        attempt.setFinalizationPending(true);
        PracticalAttemptEventReceiptEntity pending = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, false, "COMPLETED",
                new BigDecimal("70"), "corr-1", false);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(List.of(pending));
        when(completion.recordPartialResultForClosedAttempt(ATTEMPT_ID, new BigDecimal("70"))).thenReturn(true);

        assertThat(closures.closeCorrectionAsExpired(ATTEMPT_ID, NOW.minusDays(7))).isTrue();

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(attempt.getClosureReason()).isEqualTo("EXPIRED");
        assertThat(attempt.getFinalizationPending()).isFalse();
        assertThat(attempt.getCorrectionId()).isEqualTo("corr-1");
        assertThat(attempt.getRequiredMinimumsMet()).isFalse();
        assertThat(pending.isProcessed()).isTrue();
        verify(completion).recordPartialResultForClosedAttempt(ATTEMPT_ID, new BigDecimal("70"));
        verify(receipts).save(pending);
        verify(attempts, atLeastOnce()).save(attempt);
        verify(outbox).saveAbortedClosure(attempt, "EXPIRED", ClosureCause.CORRECTION_DEADLINE);
    }

    @Test
    void closeCorrectionAsExpiredRetainsZeroForADeferredCompilationFailure() {
        AttemptEntity attempt = submittedAttempt();
        attempt.setSubmittedAt(NOW.minusDays(10));
        attempt.setFinalizationPending(true);
        PracticalAttemptEventReceiptEntity pending = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, false, "NO_COMPILE", null);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(List.of(pending));
        when(completion.recordPartialResultForClosedAttempt(ATTEMPT_ID, BigDecimal.ZERO)).thenReturn(true);

        assertThat(closures.closeCorrectionAsExpired(ATTEMPT_ID, NOW.minusDays(7))).isTrue();

        assertThat(pending.isProcessed()).isTrue();
        assertThat(attempt.getCorrectionId()).isNull();
        verify(completion).recordPartialResultForClosedAttempt(ATTEMPT_ID, BigDecimal.ZERO);
        verify(receipts).save(pending);
    }

    @Test
    void closeCorrectionAsExpiredDoesNotRetainANormalFinalization() {
        AttemptEntity attempt = submittedAttempt();
        attempt.setSubmittedAt(NOW.minusDays(10));
        attempt.setFinalizationPending(false);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        assertThat(closures.closeCorrectionAsExpired(ATTEMPT_ID, NOW.minusDays(7))).isTrue();

        verifyNoInteractions(completion, receipts);
    }

    @Test
    void closeCorrectionAsExpiredSkipsAnAmbiguousDeferredCorrection() {
        AttemptEntity attempt = submittedAttempt();
        attempt.setSubmittedAt(NOW.minusDays(10));
        attempt.setFinalizationPending(true);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(List.of(
                new PracticalAttemptEventReceiptEntity(
                        UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, false, "COMPLETED",
                        new BigDecimal("70"), "corr-1"),
                new PracticalAttemptEventReceiptEntity(
                        UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, false, "COMPLETED",
                        new BigDecimal("80"), "corr-2")));

        assertThat(closures.closeCorrectionAsExpired(ATTEMPT_ID, NOW.minusDays(7))).isTrue();

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.FAILED);
        verifyNoInteractions(completion);
        verify(receipts, never()).save(any());
    }

    @Test
    void closeLostTheoreticalAsCancelledClosesStartedAttemptAndSkipsOthers() {
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.empty());
        assertThat(closures.closeLostTheoreticalAsCancelled(ATTEMPT_ID)).isFalse();

        AttemptEntity pending = submittedAttempt();
        pending.setStatus(AttemptStatus.STARTED);
        pending.setFinalizationPending(true);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(pending));
        assertThat(closures.closeLostTheoreticalAsCancelled(ATTEMPT_ID)).isFalse();

        AttemptEntity started = submittedAttempt();
        started.setStatus(AttemptStatus.STARTED);
        started.setFinalizationPending(false);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(started));
        assertThat(closures.closeLostTheoreticalAsCancelled(ATTEMPT_ID)).isTrue();
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(started.getClosureReason()).isEqualTo("CANCELLED");
    }

    private AttemptEntity submittedAttempt() {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .challengeId(CHALLENGE_ID)
                .courseId(COURSE_ID)
                .status(AttemptStatus.SUBMITTED)
                .build();
    }
}
