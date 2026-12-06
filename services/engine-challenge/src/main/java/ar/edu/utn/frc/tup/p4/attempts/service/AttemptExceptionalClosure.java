package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureCause;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Owns exceptional attempt state transitions and their closure records. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttemptExceptionalClosure {
    /** Lifecycle outcome and missing-attempt logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptExceptionalClosure.class);
    /** Closure detail of an attempt the theoretical service no longer holds. */
    static final String LOST_THEORETICAL_DETAIL = "THEORY_ATTEMPT_NOT_FOUND";
    /** Closure detail of an attempt the practical service no longer holds. */
    static final String LOST_PRACTICAL_DETAIL = "PRACTICAL_ATTEMPT_LOST";

    /** Attempt lookup and lifecycle state persistence. */
    private final AttemptRepository attempts;
    /** Same-transaction closure event persistence. */
    private final AttemptClosureOutbox closures;
    /** Synchronous progress projection update. */
    private final ProgressProjectionService progress;
    /** Clock used for terminal timestamps. */
    private final Clock clock;
    /** Deferred partial-grade retention, present in the full runtime and the closure slice. */
    private DeferredCorrectionRetention deferredCorrections;

    /** Creates the exceptional closure use case.
     * @param attemptRepository attempt lookup and persistence
     * @param closureOutbox closure event persistence
     * @param progressProjection synchronous projection update
     * @param timeSource timestamp source
     */
    public AttemptExceptionalClosure(
            AttemptRepository attemptRepository,
            AttemptClosureOutbox closureOutbox,
            ProgressProjectionService progressProjection,
            Clock timeSource) {
        attempts = attemptRepository;
        closures = closureOutbox;
        progress = progressProjection;
        clock = timeSource;
    }

    /** Supplies retention where correction processing is composed, not in the opening-only slice.
     * @param retention deferred correction retention capability
     */
    @Autowired(required = false)
    public void setDeferredCorrectionSupport(DeferredCorrectionRetention retention) {
        deferredCorrections = retention;
    }

    /** Expires a timer still overdue under lock.
     * @param attemptId attempt to expire
     * @return true when this call closed the attempt
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean closeActiveAsExpired(UUID attemptId) {
        AttemptEntity attempt = findClosable(attemptId, ClosureReason.EXPIRED);
        return AttemptExpirationPolicy.isActiveExpired(attempt, LocalDateTime.now(clock))
                && expire(attempt, ClosureCause.TIME_LIMIT_CLOSE);
    }

    /** Expires correction waits without aborting manual or AI evaluation work.
     * @param attemptId attempt to expire
     * @param cutoff exclusive correction submission deadline used by the sweep
     * @return true when this call closed the attempt
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean closeCorrectionAsExpired(UUID attemptId, LocalDateTime cutoff) {
        AttemptEntity attempt = findClosable(attemptId, ClosureReason.EXPIRED);
        if (!AttemptExpirationPolicy.isCorrectionOverdue(attempt, cutoff)) {
            return false;
        }
        // The authoritative finalization may never arrive: keep the grade of the correction that
        // was already received before the deadline closes the attempt.
        boolean deferredFinalizationPending = Boolean.TRUE.equals(attempt.getFinalizationPending());
        expire(attempt, ClosureCause.CORRECTION_DEADLINE);
        if (deferredFinalizationPending) {
            retainDeferredPartialResult(attempt);
        }
        return true;
    }

    /**
     * Closes an attempt whose automatic correction never answered.
     *
     * <p>A theoretical attempt is corrected automatically and immediately: if it is still waiting
     * after the configured timeout, the result is not coming. It closes with the same cause as any
     * other correction deadline, so Accounting releases the life the attempt was holding, and it
     * leaves the retry budget untouched, because it never produced a verdict the student could
     * have failed.
     *
     * @param attemptId attempt identity
     * @param cutoff exclusive submission deadline of the automatic correction
     * @return true when this call closed the attempt
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean closeAutoEvaluationAsExpired(UUID attemptId, LocalDateTime cutoff) {
        AttemptEntity attempt = findClosable(attemptId, ClosureReason.EXPIRED);
        if (!isAutomaticCorrectionOverdue(attempt, cutoff)
                || !attempts.isAutomaticTheoreticalCorrection(attemptId)) {
            return false;
        }
        attempt.setCountsTowardBudget(Boolean.FALSE);
        applyClosure(attempt, ClosureReason.EXPIRED, null, null, ClosureCause.CORRECTION_DEADLINE);
        LOGGER.info("AUTO_EVALUATION_TIMEOUT_CLOSED intentoId={} desafioId={}",
                attempt.getId(), attempt.getChallengeId());
        return true;
    }

    /**
     * Whether a locked attempt is still waiting for a correction that should have been automatic.
     * @param attempt locked attempt, or null when missing
     * @param cutoff exclusive submission deadline
     * @return true when the attempt is waiting past the cutoff and no correction is running
     */
    private static boolean isAutomaticCorrectionOverdue(AttemptEntity attempt, LocalDateTime cutoff) {
        return attempt != null && attempt.getStatus() == AttemptStatus.SUBMITTED
                && !Boolean.TRUE.equals(attempt.getAiEvaluationPending())
                && attempt.getSubmittedAt() != null && attempt.getSubmittedAt().isBefore(cutoff);
    }

    /** Stores the known score of a deferred correction on the attempt that just expired.
     * The closure stays FAILED/EXPIRED and no reward is calculated from an unknown finalization
     * instant: only the academic partial result is kept, in this same transaction.
     * @param attempt attempt just expired
     */
    private void retainDeferredPartialResult(AttemptEntity attempt) {
        if (deferredCorrections == null) {
            LOGGER.warn("DEFERRED_PARTIAL_RESULT_NOT_RETAINED attemptId={} reason=completion-unavailable",
                    attempt.getId());
            return;
        }
        deferredCorrections.retain(attempt);
    }

    private boolean expire(AttemptEntity attempt, ClosureCause cause) {
        applyClosure(attempt, ClosureReason.EXPIRED, null, null, cause);
        LOGGER.info("INTENTO_VENCIDO_CERRADO intentoId={} desafioId={}",
                attempt.getId(), attempt.getChallengeId());
        return true;
    }

    /**
     * Closes an attempt awaiting manual instructor grading (PENDING_MANUAL) that exceeded the deadline cutoff.
     *
     * @param attemptId unique identifier of the attempt
     * @param cutoff maximum deadline instant for manual grading
     * @return true if the attempt was closed due to expiration, false otherwise
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean closePendingManualAsExpired(UUID attemptId, LocalDateTime cutoff) {
        AttemptEntity attempt = findClosable(attemptId, ClosureReason.EXPIRED);
        return AttemptExpirationPolicy.isManualOverdue(attempt, cutoff)
                && expire(attempt, ClosureCause.CORRECTION_DEADLINE);
    }

    /**
     * Cancels an attempt in the caller's transaction. A staff annulment returns the attempt to the
     * student: it stops consuming the retry budget, so the next opening starts a new one instead of
     * being refused with {@code attempts-exhausted}. Rewards already granted stay untouched.
     * @param attemptId attempt to cancel
     * @param reason cancellation detail
     * @param performer staff actor
     */
    @Transactional
    public void closeAsCancelled(UUID attemptId, String reason, ClosurePerformer performer) {
        AttemptEntity attempt = findClosable(attemptId, ClosureReason.CANCELLED);
        if (attempt == null) {
            return;
        }
        attempt.setCountsTowardBudget(Boolean.FALSE);
        attempt.setStaffAnnulled(performer != null
                && (ClosurePerformer.ROLE_PROFESSOR.equals(performer.role())
                        || ClosurePerformer.ROLE_ADMIN.equals(performer.role())));
        applyClosure(attempt, ClosureReason.CANCELLED, performer, reason, null);
        String loggedReason = (reason != null && !reason.isBlank()) ? reason : ClosureReason.CANCELLED.name();
        LOGGER.info("INTENTO_CANCELADO_CERRADO intentoId={} desafioId={} reason={}",
                attempt.getId(), attempt.getChallengeId(), loggedReason);
    }

    /** Cancels a started theoretical attempt that the theoretical service no longer holds.
     * The student can neither resume nor submit it, so it would keep the reserved life forever.
     * The cancellation closure lets Accounting release that life; the retry budget marker is left
     * untouched. The row lock serializes it with a late submission: an attempt that is no longer
     * STARTED, or whose finalization is already pending, is never closed here, so it runs once.
     * @param attemptId attempt identity
     * @return whether this call closed the attempt
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean closeLostTheoreticalAsCancelled(UUID attemptId) {
        AttemptEntity attempt = lockedLostCandidate(attemptId);
        if (attempt == null) {
            return false;
        }
        applyClosure(attempt, ClosureReason.CANCELLED, null, LOST_THEORETICAL_DETAIL, null);
        LOGGER.info("THEORETICAL_ATTEMPT_LOST_CANCELLED attemptId={} challengeId={}",
                attempt.getId(), attempt.getChallengeId());
        return true;
    }

    /** Cancels a started practical attempt that the practical service no longer holds.
     * The student can neither open its workspace nor submit, and reopening the challenge only
     * resumes it, so it would block the challenge and keep the reserved life forever. The
     * cancellation closure lets Accounting release that life, and the attempt leaves the retry
     * budget because the student never had a workspace to fail in. An attempt started at or after
     * the cutoff is left alone, so a row that the practical service is still persisting is never
     * cancelled, and one with no start instant keeps waiting too, because its age cannot be proven.
     * The row lock serializes it with a late submission, as for a theoretical attempt.
     * @param attemptId attempt identity
     * @param startedBefore exclusive start cutoff that ends the grace period
     * @return whether this call closed the attempt
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean closeLostPracticalAsCancelled(UUID attemptId, LocalDateTime startedBefore) {
        AttemptEntity attempt = lockedLostCandidate(attemptId);
        if (attempt == null) {
            return false;
        }
        if (attempt.getStartedAt() == null) {
            // Without a start instant the grace cannot be proven, so the row keeps waiting; the log
            // keeps a start-less row visible instead of stuck in silence.
            LOGGER.info("PRACTICAL_ATTEMPT_LOST_START_UNKNOWN attemptId={} challengeId={}",
                    attempt.getId(), attempt.getChallengeId());
            return false;
        }
        if (!attempt.getStartedAt().isBefore(startedBefore)) {
            return false;
        }
        attempt.setCountsTowardBudget(Boolean.FALSE);
        applyClosure(attempt, ClosureReason.CANCELLED, null, LOST_PRACTICAL_DETAIL, null);
        LOGGER.info("PRACTICAL_ATTEMPT_LOST_CANCELLED attemptId={} challengeId={}",
                attempt.getId(), attempt.getChallengeId());
        return true;
    }

    // Only a STARTED attempt without a pending finalization can be lost; the lock comes first.
    private AttemptEntity lockedLostCandidate(UUID attemptId) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId).orElse(null);
        if (attempt == null || attempt.getStatus() != AttemptStatus.STARTED
                || Boolean.TRUE.equals(attempt.getFinalizationPending())) {
            return null;
        }
        return attempt;
    }

    /** Cancels a provisioning attempt that never activated, whatever its budget marker.
     * The row lock serializes the cancellation with an activation, so an attempt that already
     * started is never closed here. An attempt that never started does not consume the
     * student's retry budget: a synchronous row carries null, which the budget count treats
     * as consumed, while an asynchronous one already carries false. This is what makes the
     * cancellation report of the contract true for both paths: the next opening creates a
     * new identity without spending a retry.
     * @param attemptId attempt identity
     * @param detail provisioning failure or timeout
     * @return whether this call closed the pending attempt
     */
    @Transactional
    public boolean closeProvisioningAsCancelled(UUID attemptId, String detail) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId).orElse(null);
        if (attempt == null || attempt.getStatus() != AttemptStatus.PROVISIONING
                || attempt.isReleaseReconciliationRequired()) {
            return false;
        }
        boolean abortOwed = Boolean.FALSE.equals(attempt.getCountsTowardBudget())
                && attempt.getPracticalAbortRequestedAt() != null
                && attempt.getPracticalAbortConfirmedAt() == null;
        if (abortOwed) {
            // The remote abort effect is not fenced yet: closing here could refund an attempt
            // Tema 05 still serves. The continuation retries the abort first.
            LOGGER.info("PRACTICAL_TECHNICAL_ABORT_DEFERRED attemptId={}", attemptId);
            return false;
        }
        if (attempt.getReservationRequestedAt() != null && attempt.getReservationConfirmedAt() == null) {
            // The reservation outcome is still unknown. Closing now would enqueue a closure event
            // without the items/hold it may have to release; wait until the checkpoint is settled.
            LOGGER.info("PRACTICAL_PROVISIONING_CANCEL_DEFERRED attemptId={}", attemptId);
            return false;
        }
        attempt.setCountsTowardBudget(Boolean.FALSE);
        applyClosure(attempt, ClosureReason.CANCELLED, null, detail, null);
        LOGGER.info("PRACTICAL_PROVISIONING_CANCELLED attemptId={} detail={}", attemptId, detail);
        return true;
    }

    /** Cancels a synchronous provisioning attempt older than the configured provisioning age.
     * The cutoff and the status are revalidated under the row lock, so an attempt that activated
     * while the sweep was reading candidates is left untouched.
     * @param attemptId attempt identity
     * @param createdBefore exclusive cutoff over the provisioning creation instant
     * @param detail timeout detail
     * @return whether this call closed the stale attempt
     */
    @Transactional
    public boolean closeStaleProvisioningAsCancelled(
            UUID attemptId, LocalDateTime createdBefore, String detail) {
        if (attemptId == null || createdBefore == null) {
            return false;
        }
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId).orElse(null);
        if (!AttemptExpirationPolicy.isStaleSyncProvisioning(attempt, createdBefore)) {
            return false;
        }
        // shortcut: an ambiguous crashed sync opening stays pending until the same identity
        // is resumed; without a remote fence, timeout cannot safely compensate in-flight work.
        if (attempt.getReservationRequestedAt() != null) {
            return false;
        }
        attempt.setCountsTowardBudget(Boolean.FALSE);
        applyClosure(attempt, ClosureReason.CANCELLED, null, detail, null);
        LOGGER.info("SYNC_PROVISIONING_CANCELLED attemptId={} detail={}", attemptId, detail);
        return true;
    }

    /**
     * Closes an abandoned attempt in an independent transaction after rechecking the sweep cutoff.
     * An attempt that resumed, submitted or stopped being late under the lock is left untouched.
     *
     * @param attemptId unique identifier of the attempt
     * @param cutoff exclusive inactivity cutoff used by the sweep
     * @return true if the attempt was closed as abandoned, false otherwise
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean closeAsAbandoned(UUID attemptId, LocalDateTime cutoff) {
        AttemptEntity attempt = findClosable(attemptId, ClosureReason.ABANDONED);
        if (!AttemptExpirationPolicy.isAbandoned(attempt, cutoff)) {
            return false;
        }
        applyClosure(attempt, ClosureReason.ABANDONED, null, null, null);
        LOGGER.info("INTENTO_ABANDONADO_CERRADO intentoId={} desafioId={}",
                attempt.getId(), attempt.getChallengeId());
        return true;
    }

    private AttemptEntity findClosable(UUID attemptId, ClosureReason reason) {
        // Expiration and abandonment race with correction callbacks and late submissions.
        // Keep pessimistic row lock for both to guarantee transactional isolation.
        AttemptEntity attempt = (reason == ClosureReason.EXPIRED || reason == ClosureReason.ABANDONED
                ? attempts.findByIdForUpdate(attemptId) : attempts.findById(attemptId)).orElse(null);
        String incidentSuffix = switch (reason) {
            case EXPIRED -> "EXPIRACION";
            case CANCELLED -> "CANCELACION";
            case ABANDONED -> "ABANDONO";
        };
        if (attempt == null) {
            LOGGER.warn("INCIDENTE_INTENTO_NO_ENCONTRADO_{} intentoId={}", incidentSuffix, attemptId);
            return null;
        }
        if (isTerminal(attempt.getStatus())) {
            LOGGER.info("INCIDENTE_INTENTO_YA_CERRADO_{} intentoId={} status={}",
                    incidentSuffix, attempt.getId(), attempt.getStatus());
            return null;
        }
        return attempt;
    }

    private boolean isTerminal(AttemptStatus status) {
        return status == AttemptStatus.COMPLETED || status == AttemptStatus.FAILED;
    }

    private void applyClosure(
            AttemptEntity attempt, ClosureReason reason, ClosurePerformer performer, String detail, ClosureCause cause) {
        LocalDateTime now = LocalDateTime.now(clock);
        attempt.setStatus(AttemptStatus.FAILED);
        attempt.setClosureReason(reason.name());
        attempt.setAiEvaluationPending(false);
        attempt.setFinalizationPending(false);
        attempt.setCompletedAt(now);
        attempt.setUpdatedAt(now);
        closures.cancelScheduledExpiration(attempt.getId());
        if (cause != null) {
            if (performer == null && detail == null) {
                closures.saveAbortedClosure(attempt, reason.name(), cause);
            } else {
                closures.saveAbortedClosure(attempt, reason.name(), performer, detail, cause);
            }
        } else if (reason == ClosureReason.CANCELLED) {
            closures.saveAbortedClosure(attempt, reason.name(), performer, detail);
        } else {
            closures.saveAbortedClosure(attempt, reason.name());
        }
        attempts.save(attempt);
        progress.updateOnAttemptClosed(
                attempt.getStudentId(), attempt.getChallengeId(), attempt.getCourseId(), attempt.getStudentId());
    }
}
