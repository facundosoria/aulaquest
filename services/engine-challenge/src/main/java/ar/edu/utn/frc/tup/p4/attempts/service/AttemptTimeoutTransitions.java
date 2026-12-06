package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Applies transactional timeout transitions with pessimistic locking. */
@Service
public class AttemptTimeoutTransitions {
    /** Failure and lifecycle outcome logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptTimeoutTransitions.class);

    /** Attempt lookup and persistence. */
    private final AttemptRepository attempts;
    /** Outbox event manager for scheduled expiration alarms. */
    private final AttemptClosureOutbox closures;
    /** Challenge type lookup to preserve theoretical timeout notifications. */
    private final ChallengeRepository challenges;
    /** Server resolution duration calculator. */
    private final AttemptResolutionDuration resolutionDuration;
    /** Clock used for timestamps. */
    private final Clock clock;

    /** Creates the timeout transitions component with default duration calculator.
     * @param attemptRepository attempt persistence
     * @param closureOutbox outbox event manager
     * @param challengeRepository challenge type lookup
     * @param timeSource clock used for timestamps
     */
    @Autowired
    public AttemptTimeoutTransitions(
            AttemptRepository attemptRepository,
            AttemptClosureOutbox closureOutbox,
            ChallengeRepository challengeRepository,
            Clock timeSource) {
        this(attemptRepository, closureOutbox, challengeRepository, new AttemptResolutionDuration(), timeSource);
    }

    /** Creates the timeout transitions component with explicit duration calculator.
     * @param attemptRepository attempt persistence
     * @param closureOutbox outbox event manager
     * @param challengeRepository challenge type lookup
     * @param durationCalculator resolution duration calculator
     * @param timeSource clock used for timestamps
     */
    public AttemptTimeoutTransitions(
            AttemptRepository attemptRepository,
            AttemptClosureOutbox closureOutbox,
            ChallengeRepository challengeRepository,
            AttemptResolutionDuration durationCalculator,
            Clock timeSource) {
        this.attempts = attemptRepository;
        this.closures = closureOutbox;
        this.challenges = challengeRepository;
        this.resolutionDuration = durationCalculator != null ? durationCalculator : new AttemptResolutionDuration();
        this.clock = timeSource;
    }

    /** Auto-submits an expired attempt in an isolated transaction.
     * @param attemptId attempt to auto-submit
     * @return true if the attempt was transitioned
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean autoSubmit(UUID attemptId) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId).orElse(null);
        if (attempt == null) {
            LOGGER.warn("ATTEMPT_TIMEOUT_SUBMIT_NOT_FOUND intentoId={}", attemptId);
            return false;
        }
        if (attempt.getStatus() != AttemptStatus.STARTED) {
            LOGGER.info("ATTEMPT_TIMEOUT_SUBMIT_NOT_STARTED intentoId={} status={}",
                    attemptId, attempt.getStatus());
            return false;
        }

        LocalDateTime now = LocalDateTime.now(clock);
        if (attempt.getExpiresAt() == null || attempt.getExpiresAt().isAfter(now)) {
            return false;
        }
        LocalDateTime submittedAt = attempt.getExpiresAt();
        if (attempt.getStartedAt() != null && submittedAt.isBefore(attempt.getStartedAt())) {
            return false;
        }
        attempt.setFinalizationPending(true);
        attempt.setStatus(AttemptStatus.SUBMITTED);
        attempt.setSubmittedAt(submittedAt);
        attempt.setIsLate(true);
        if (attempt.getStartedAt() != null) {
            long duration = (resolutionDuration != null)
                    ? resolutionDuration.calculate(attempt.getStartedAt(), submittedAt)
                    : Duration.between(attempt.getStartedAt(), submittedAt).getSeconds();
            attempt.setResolutionDurationSeconds(duration);
        }
        attempt.setUpdatedAt(now);
        recordAutoSubmitEvents(attempt, now);
        attempts.saveAndFlush(attempt);
        LOGGER.info("ATTEMPT_TIMEOUT_AUTO_SUBMITTED intentoId={}", attempt.getId());
        return true;
    }

    /**
     * Updates the scheduled timeout alarm and emits the status-change event.
     *
     * @param attempt auto-submitted attempt
     * @param now current timestamp
     */
    private void recordAutoSubmitEvents(AttemptEntity attempt, LocalDateTime now) {
        if (closures == null) {
            return;
        }
        UUID challengeId = attempt.getChallengeId();
        boolean theoretical = challengeId != null
                && challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL);
        if (theoretical) {
            closures.expediteScheduledExpiration(attempt.getId(), now);
        } else {
            closures.cancelScheduledExpiration(attempt.getId());
        }
        ChallengeType contentType = challengeId == null
                ? null
                : (theoretical ? ChallengeType.THEORETICAL : ChallengeType.PRACTICAL);
        closures.recordStatusChange(attempt, contentType);
    }

    /** Marks an active attempt as late in an isolated transaction
     * while keeping its status in STARTED.
     * @param attemptId attempt to mark late
     * @return true if the attempt was flagged
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markLate(UUID attemptId) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId).orElse(null);
        if (attempt == null) {
            LOGGER.warn("ATTEMPT_TIMEOUT_MARK_LATE_NOT_FOUND intentoId={}", attemptId);
            return false;
        }
        if (attempt.getStatus() != AttemptStatus.STARTED) {
            LOGGER.info("ATTEMPT_TIMEOUT_MARK_LATE_NOT_STARTED intentoId={} status={}",
                    attemptId, attempt.getStatus());
            return false;
        }
        if (Boolean.TRUE.equals(attempt.getIsLate())) {
            return false;
        }

        LocalDateTime now = LocalDateTime.now(clock);
        if (attempt.getExpiresAt() == null || attempt.getExpiresAt().isAfter(now)) {
            return false;
        }
        attempt.setIsLate(true);
        attempt.setUpdatedAt(now);
        attempts.saveAndFlush(attempt);
        LOGGER.info("ATTEMPT_TIMEOUT_MARKED_LATE intentoId={}", attempt.getId());
        return true;
    }
}
