package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.Clock;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * Scheduled sweep service for expired attempts, active timeout processing,
 * and prolonged inactivity closure of abandoned attempts (G09-HU40).
 *
 * <p>Executes six sequential cleanup and reconciliation phases:
 * <ol>
 *   <li>Expiration of practical submissions awaiting automatic correction (T05).</li>
 *   <li>Expiration or recovery of theoretical questionnaires (T04) via reconciliation.</li>
 *   <li>Processing of active timeouts in STARTED according to configured academic policy.</li>
 *   <li>Abandonment closure of STARTED attempts marked as late without submission.</li>
 *   <li>Cancellation of synchronous openings that never activated.</li>
 *   <li>Expiration closure of overdue attempts awaiting manual instructor grading.</li>
 * </ol>
 *
 * <p>Each individual transition runs in an isolated transaction to guarantee resilience.
 */
@Service
@ConditionalOnProperty(name = "app.correction.expiration-enabled", havingValue = "true")
@SuppressWarnings("PMD.CommentSize")
public class AttemptExpirationSweep {
    /** Failure logger for per-attempt expiration isolation. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptExpirationSweep.class);
    /** Cancellation detail for a synchronous opening that outlived its provisioning age. */
    private static final String STALE_PROVISIONING_TIMEOUT = "SYNC_PROVISIONING_TIMEOUT";
    /** Largest stale-provisioning batch handled per run. */
    public static final int PROVISIONING_BATCH = 50;

    /** Candidate reader that owns every phase cutoff. */
    private final AttemptExpirationCandidates candidates;
    /** Per-attempt isolated expiration transition. */
    private final AttemptExceptionalClosure closures;
    /** Per-attempt isolated timeout transition operations. */
    private final AttemptTimeoutTransitions timeoutTransitions;
    /** Challenge version query source for timeout policies. */
    private final ChallengeVersionRepository versions;
    /** Challenge type lookup for the type-specific timeout default; null only in hand-built tests. */
    private ChallengeRepository challenges;
    /** Optional theoretical reconciler for pre-expiry verification. */
    private final TheoreticalCorrectionReconciler theoreticalReconciler;
    /** Deferred reward finalizer for attempts awaiting their AI evaluation. */
    private AttemptRewardFinalizer aiFinalizer;

    /** Creates the expiration sweep with full timeout policy support and theoretical reconciliation.
     * @param attemptRepository overdue attempt query
     * @param exceptionalClosure isolated closure operation
     * @param timeoutOperations isolated timeout transition operations
     * @param versionRepository version query for attempt settings
     * @param reconciler optional theoretical reconciler
     * @param timeSource clock used to calculate deadlines
     * @param properties configured correction deadlines
     */
    @Autowired
    public AttemptExpirationSweep(
            AttemptRepository attemptRepository,
            AttemptExceptionalClosure exceptionalClosure,
            AttemptTimeoutTransitions timeoutOperations,
            ChallengeVersionRepository versionRepository,
            @Autowired(required = false) TheoreticalCorrectionReconciler reconciler,
            Clock timeSource,
            AttemptExpirationProperties properties) {
        closures = exceptionalClosure;
        this.timeoutTransitions = timeoutOperations;
        versions = versionRepository;
        theoreticalReconciler = reconciler;
        candidates = new AttemptExpirationCandidates(attemptRepository, timeSource, properties, PROVISIONING_BATCH);
    }

    /** Creates the expiration sweep without theoretical pre-check dependencies.
     * @param attemptRepository overdue attempt query
     * @param exceptionalClosure isolated closure operation
     * @param timeoutOperations isolated timeout transition operations
     * @param versionRepository version query for attempt settings
     * @param timeSource clock used to calculate deadlines
     * @param practicalDeadlineHours configured practical correction deadline
     * @param theoreticalDeadlineHours configured theoretical correction deadline
     */
    public AttemptExpirationSweep(
            AttemptRepository attemptRepository,
            AttemptExceptionalClosure exceptionalClosure,
            AttemptTimeoutTransitions timeoutOperations,
            ChallengeVersionRepository versionRepository,
            Clock timeSource,
            long practicalDeadlineHours,
            long theoreticalDeadlineHours) {
        this(attemptRepository, exceptionalClosure, timeoutOperations, versionRepository, null,
                timeSource, new AttemptExpirationProperties(practicalDeadlineHours, theoreticalDeadlineHours));
    }

    /** Backward-compatible constructor for testing without timeout dependencies.
     * @param attemptRepository overdue attempt query
     * @param exceptionalClosure isolated closure operation
     * @param timeSource clock used to calculate deadlines
     * @param practicalDeadlineHours configured practical correction deadline
     * @param theoreticalDeadlineHours configured theoretical correction deadline
     */
    public AttemptExpirationSweep(
            AttemptRepository attemptRepository,
            AttemptExceptionalClosure exceptionalClosure,
            Clock timeSource,
            long practicalDeadlineHours,
            long theoreticalDeadlineHours) {
        this(attemptRepository, exceptionalClosure, null, null, timeSource,
                practicalDeadlineHours, theoreticalDeadlineHours);
    }

    /** Injects the challenge type lookup used to resolve the type-specific timeout default.
     * The runtime composition always provides it; hand-built tests keep it unset and fall
     * back to the practical default until they call this setter.
     * @param challengeRepository challenge type lookup
     */
    @Autowired
    public void setChallenges(ChallengeRepository challengeRepository) {
        this.challenges = challengeRepository;
    }

    /** Injects the deferred reward finalizer used for AI-pending timeouts.
     *
     * <p>Required in the runtime composition: Spring fails fast at startup when the bean is
     * missing instead of silently falling back to plain expiration. It stays unset only for
     * manually constructed instances (unit tests without an AI-pending path), where the sweep
     * keeps the pre-existing expiration behavior.
     * @param rewardFinalizer deferred reward finalization
     */
    @Autowired
    public void setAiFinalizer(AttemptRewardFinalizer rewardFinalizer) {
        this.aiFinalizer = rewardFinalizer;
    }

    /** Closes overdue attempts and processes active time-limit timeouts.
     * @return number of attempts closed or transitioned by this sweep
     */
    public long expireOverdueAttempts() {
        long count = expireOverdueByType(ChallengeType.PRACTICAL);
        count += expireOverdueByType(ChallengeType.THEORETICAL);
        count += processActiveTimeouts();
        count += processAbandonedStartedAttempts();
        count += processStaleProvisioningAttempts();
        count += processOverduePendingManual();
        return count;
    }

    /**
     * Processes and closes attempts in STARTED status flagged as late (isLate = true) that have
     * exceeded the maximum inactivity tolerance deadline without submitting (G09-HU40).
     *
     * <p>Prevents indefinite resource retention and orphaned attempts when the configured policy
     * is MARK_LATE and the student never resumes or delivers their work.
     *
     * @return number of abandoned attempts successfully closed in this sweep
     */
    public long processAbandonedStartedAttempts() {
        AttemptExpirationCandidates.Phase<AttemptEntity> phase = candidates.abandonedLate();
        long count = 0;
        for (AttemptExpirationCandidates.Candidate<AttemptEntity> candidate : phase.candidates()) {
            AttemptEntity attempt = candidate.value();
            try {
                if (closures.closeAsAbandoned(attempt.getId(), candidate.cutoff())) {
                    count++;
                }
            } catch (Exception exception) {
                LOGGER.error("ATTEMPT_ABANDONED_EXPIRATION_FAILED attemptId={}", attempt.getId(), exception);
            }
        }
        return count;
    }

    /**
     * Cancels synchronous openings that never activated and outlived the configured provisioning age.
     * Only rows without the asynchronous pending marker are candidates, and the closure revalidates the
     * cutoff and the status under the row lock, so an opening that just activated is never closed.
     *
     * @return number of stale openings cancelled in this sweep
     */
    public long processStaleProvisioningAttempts() {
        AttemptExpirationCandidates.Phase<UUID> phase = candidates.staleProvisioning();
        long cancelled = 0;
        for (AttemptExpirationCandidates.Candidate<UUID> candidate : phase.candidates()) {
            UUID attemptId = candidate.value();
            try {
                if (closures.closeStaleProvisioningAsCancelled(
                        attemptId, candidate.cutoff(), STALE_PROVISIONING_TIMEOUT)) {
                    cancelled++;
                }
            } catch (Exception exception) {
                LOGGER.error("ATTEMPT_STALE_PROVISIONING_EXPIRATION_FAILED attemptId={}", attemptId, exception);
            }
        }
        return cancelled;
    }

    /**
     * Processes and closes attempts awaiting manual grading (PENDING_MANUAL) whose waiting time
     * exceeded the maximum deadline without instructor intervention (G09-HU40).
     *
     * <p>Applies exceptional closure by expiration to unblock closure event emission
     * and persist definitive results in course projections and outbox when enabled.
     *
     * @return number of overdue pending manual attempts closed in this sweep
     */
    public long processOverduePendingManual() {
        AttemptExpirationCandidates.Phase<AttemptEntity> phase = candidates.pendingManual();
        long count = 0;
        for (AttemptExpirationCandidates.Candidate<AttemptEntity> candidate : phase.candidates()) {
            AttemptEntity attempt = candidate.value();
            try {
                if (closures.closePendingManualAsExpired(attempt.getId(), candidate.cutoff())) {
                    count++;
                }
            } catch (Exception exception) {
                LOGGER.error("ATTEMPT_PENDING_MANUAL_EXPIRATION_FAILED attemptId={}", attempt.getId(), exception);
            }
        }
        return count;
    }

    /** Processes active attempts in STARTED status that reached their time limit.
     * @return number of active attempts processed
     */
    public long processActiveTimeouts() {
        if (versions == null || timeoutTransitions == null) {
            return 0;
        }
        AttemptExpirationCandidates.Phase<AttemptEntity> phase = candidates.activeExpired();
        long processed = 0;
        for (AttemptExpirationCandidates.Candidate<AttemptEntity> candidate : phase.candidates()) {
            AttemptEntity attempt = candidate.value();
            try {
                if (processExpiredAttempt(attempt)) {
                    processed++;
                }
            } catch (Exception exception) {
                LOGGER.error("ATTEMPT_TIMEOUT_PROCESSING_FAILED attemptId={}", attempt.getId(), exception);
            }
        }
        return processed;
    }

    private boolean processExpiredAttempt(AttemptEntity attempt) {
        if (attempt.getStatus() != AttemptStatus.STARTED) {
            return false;
        }
        ChallengeVersionEntity version = versions.findById(attempt.getChallengeVersionId()).orElse(null);
        TimeLimitAction action = AttemptExpirationPolicy.effectiveAction(version, challengeTypeOf(attempt));
        // A SUBMIT attempt whose own deadline precedes its start cannot produce a coherent duration,
        // so it is expired instead. MARK_LATE keeps its documented late-acceptance flow, and CLOSE
        // already closes the attempt.
        if (action == TimeLimitAction.SUBMIT && isInvertedDeadline(attempt)) {
            return closures.closeActiveAsExpired(attempt.getId());
        }

        return switch (action) {
            case CLOSE -> closures.closeActiveAsExpired(attempt.getId());
            case SUBMIT -> timeoutTransitions.autoSubmit(attempt.getId());
            case MARK_LATE -> timeoutTransitions.markLate(attempt.getId());
        };
    }

    private static boolean isInvertedDeadline(AttemptEntity attempt) {
        return attempt.getStartedAt() != null && attempt.getExpiresAt() != null
                && attempt.getExpiresAt().isBefore(attempt.getStartedAt());
    }

    /**
     * Resolves the owning content type for the type-specific timeout default.
     *
     * @param attempt attempt being processed
     * @return the challenge type, or null when the lookup is unavailable in hand-built tests
     */
    private ChallengeType challengeTypeOf(AttemptEntity attempt) {
        if (challenges == null || attempt.getChallengeId() == null) {
            return null;
        }
        return challenges.findById(attempt.getChallengeId())
                .map(ChallengeEntity::getType)
                .orElse(null);
    }

    private long expireOverdueByType(ChallengeType type) {
        AttemptExpirationCandidates.Phase<AttemptEntity> phase = candidates.overdueCorrections(type);
        long closed = 0;
        for (AttemptExpirationCandidates.Candidate<AttemptEntity> candidate : phase.candidates()) {
            AttemptEntity attempt = candidate.value();
            try {
                if (type == ChallengeType.THEORETICAL && tryRecoverTheoreticalCorrection(attempt)) {
                    continue;
                }
                if (type == ChallengeType.PRACTICAL
                        && Boolean.TRUE.equals(attempt.getAiEvaluationPending())
                        && aiFinalizer != null
                        && aiFinalizer.finalizeOverdueAttempt(attempt.getId(), candidate.cutoff())) {
                    closed++;
                    continue;
                }
                if (closures.closeCorrectionAsExpired(attempt.getId(), candidate.cutoff())) {
                    closed++;
                }
            } catch (Exception exception) {
                LOGGER.error("ATTEMPT_OVERDUE_EXPIRATION_FAILED attemptId={}", attempt.getId(), exception);
            }
        }
        return closed;
    }

    private boolean tryRecoverTheoreticalCorrection(AttemptEntity attempt) {
        return theoreticalReconciler != null && theoreticalReconciler.tryRecoverCorrection(
                attempt.getId(), Boolean.TRUE.equals(attempt.getFinalizationPending()));
    }
}
