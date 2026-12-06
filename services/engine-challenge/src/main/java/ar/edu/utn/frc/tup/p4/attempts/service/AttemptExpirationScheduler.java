package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.time.LocalDateTime;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Schedules the timeout alarm from the attempt's already-frozen deadline. */
@Component
public class AttemptExpirationScheduler {
    /** Outbox event scheduler for attempt expiration. */
    private final AttemptClosureOutbox closures;
    /** Grace period in seconds added to the effective end before publishing. */
    private final int gracePeriodSeconds;

    /** Creates the expiration scheduler.
     * @param closureOutbox outbox event persistence
     * @param graceSeconds grace period before the timeout event
     */
    public AttemptExpirationScheduler(
            AttemptClosureOutbox closureOutbox,
            @Value("${app.attempts.time-limit-grace-seconds:30}") int graceSeconds) {
        closures = closureOutbox;
        gracePeriodSeconds = graceSeconds;
    }

    /** Uses the frozen expires_at and programs the alarm at that instant.
     * A version due date also expires an otherwise unlimited attempt.
     * @param attempt started attempt with startedAt set
     * @param challengeType content type
     * @param version pinned academic version
     */
    public void scheduleExpiration(
            AttemptEntity attempt, ChallengeType challengeType, ChallengeVersionEntity version) {
        LocalDateTime expiresAt = attempt.getExpiresAt();
        if (expiresAt == null) {
            // The frozen node override wins over the version value, exactly like the
            // opening does (#302); attempts opened before it keep the version limit.
            Integer timeLimit = NodeParameterRules.timeLimitMinutes(version, attempt);
            LocalDateTime timerExpiration = timeLimit != null && timeLimit > 0
                    ? attempt.getStartedAt().plusMinutes(timeLimit) : null;
            expiresAt = AttemptExpirationPolicy.effectiveEnd(timerExpiration, attempt, version);
        } else if (challengeType != ChallengeType.THEORETICAL) {
            expiresAt = AttemptExpirationPolicy.effectiveEnd(expiresAt, attempt, version);
        }
        if (expiresAt == null) {
            return;
        }
        attempt.setExpiresAt(expiresAt);
        closures.scheduleAttemptExpiration(
                attempt,
                challengeType,
                expiresAt.plusSeconds(gracePeriodSeconds),
                AttemptExpirationPolicy.effectiveAction(version, challengeType));
    }
}
