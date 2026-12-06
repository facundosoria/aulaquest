package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.time.LocalDateTime;

/**
 * Resolves attempt deadlines and time-based cleanup eligibility.
 * The student must satisfy both limits: the personal attempt timer and the
 * closing instant that caps the attempt. The earliest one wins.
 */
public final class AttemptExpirationPolicy {
    private AttemptExpirationPolicy() {
    }

    /**
     * Resolves the effective action with the type-specific default applied.
     * @param version version pinned to the attempt, or null when unknown
     * @param challengeType owning content type, or null when unknown
     * @return effective time-limit action
     */
    public static TimeLimitAction effectiveAction(
            ChallengeVersionEntity version, ChallengeType challengeType) {
        TimeLimitAction configured = version == null ? null : version.getOnTimeLimit();
        if (configured != null) {
            return configured;
        }
        return challengeType == ChallengeType.THEORETICAL
                ? TimeLimitAction.SUBMIT : TimeLimitAction.MARK_LATE;
    }

    /**
     * Returns the earliest of the personal expiration and the final version date.
     * @param expiresAt personal expiration from the timer, or null when unlimited
     * @param finalDueDate version end date capping every attempt, or null when absent
     * @return earliest end instant, or null when neither limit exists
     */
    public static LocalDateTime effectiveEnd(LocalDateTime expiresAt, LocalDateTime finalDueDate) {
        if (expiresAt == null) {
            return finalDueDate;
        }
        if (finalDueDate == null || !finalDueDate.isBefore(expiresAt)) {
            return expiresAt;
        }
        return finalDueDate;
    }

    /**
     * Returns the closing instant that caps an attempt: the one frozen by a
     * student exception, otherwise the pinned version due date. Business rule
     * (pending confirmation): the version date never applies over an exception.
     * @param frozenCloses closing instant frozen on the attempt, or null
     * @param versionDueDate pinned version due date, or null
     * @return closing instant capping the attempt, or null when it has none
     */
    public static LocalDateTime finalClose(LocalDateTime frozenCloses, LocalDateTime versionDueDate) {
        return frozenCloses != null ? frozenCloses : versionDueDate;
    }

    /**
     * Returns the closing instant that caps an attempt: its frozen exception closing
     * when present, otherwise the due date of its pinned version.
     * @param attempt attempt carrying the frozen closing, if any
     * @param version pinned version, or null when unknown
     * @return closing instant capping the attempt, or null when it has none
     */
    public static LocalDateTime attemptClose(AttemptEntity attempt, ChallengeVersionEntity version) {
        return finalClose(attempt.getEffectiveClosesAt(), version == null ? null : version.getDueDate());
    }

    /**
     * Returns the earliest of a personal expiration and the attempt closing.
     * @param expiresAt personal expiration from the timer, or null when unlimited
     * @param attempt attempt carrying the frozen closing, if any
     * @param version pinned version, or null when unknown
     * @return earliest end instant, or null when neither limit exists
     */
    public static LocalDateTime effectiveEnd(LocalDateTime expiresAt, AttemptEntity attempt,
            ChallengeVersionEntity version) {
        return effectiveEnd(expiresAt, attemptClose(attempt, version));
    }

    /** Checks that an active attempt's deadline remains expired under the lock.
     * @param attempt locked candidate, or null when missing
     * @param now current time from the application clock
     * @return whether the active timer can be closed
     */
    public static boolean isActiveExpired(AttemptEntity attempt, LocalDateTime now) {
        return attempt != null && attempt.getStatus() == AttemptStatus.STARTED
                && attempt.getExpiresAt() != null && !attempt.getExpiresAt().isAfter(now);
    }

    /** Checks that an automatic correction still exceeds its submission cutoff.
     * @param attempt locked candidate, or null when missing
     * @param cutoff exclusive correction submission cutoff
     * @return whether correction can expire without interrupting AI evaluation
     */
    public static boolean isCorrectionOverdue(AttemptEntity attempt, LocalDateTime cutoff) {
        return attempt != null && attempt.getStatus() == AttemptStatus.SUBMITTED
                && !Boolean.TRUE.equals(attempt.getAiEvaluationPending())
                && attempt.getSubmittedAt() != null && attempt.getSubmittedAt().isBefore(cutoff);
    }

    /** Checks the manual grading wait using its update or submission timestamp.
     * @param attempt locked candidate, or null when missing
     * @param cutoff exclusive manual grading cutoff
     * @return whether manual grading can expire
     */
    public static boolean isManualOverdue(AttemptEntity attempt, LocalDateTime cutoff) {
        if (attempt == null || attempt.getStatus() != AttemptStatus.PENDING_MANUAL) {
            return false;
        }
        LocalDateTime reference = attempt.getUpdatedAt() != null ? attempt.getUpdatedAt() : attempt.getSubmittedAt();
        return reference == null || reference.isBefore(cutoff);
    }

    /** Determines whether a locked attempt still satisfies the abandonment cutoff.
     * @param attempt locked candidate, or null when missing
     * @param cutoff exclusive inactivity cutoff
     * @return whether the late attempt remains open and inactive
     */
    public static boolean isAbandoned(AttemptEntity attempt, LocalDateTime cutoff) {
        if (attempt == null || cutoff == null || attempt.getStatus() != AttemptStatus.STARTED
                || !Boolean.TRUE.equals(attempt.getIsLate())) {
            return false;
        }
        LocalDateTime reference = attempt.getUpdatedAt() != null ? attempt.getUpdatedAt() : attempt.getExpiresAt();
        return reference != null && reference.isBefore(cutoff);
    }

    /** Checks the creation cutoff for a locked synchronous opening.
     * @param attempt locked candidate, or null when missing
     * @param cutoff exclusive provisioning creation cutoff
     * @return whether synchronous provisioning can be cancelled
     */
    public static boolean isStaleSyncProvisioning(AttemptEntity attempt, LocalDateTime cutoff) {
        return attempt != null && cutoff != null && attempt.getStatus() == AttemptStatus.PROVISIONING
                && !Boolean.FALSE.equals(attempt.getCountsTowardBudget())
                && attempt.getCreatedAt() != null && attempt.getCreatedAt().isBefore(cutoff);
    }

    /**
     * Flags a submission past the effective end.
     * @param submittedAt recorded submission time
     * @param effectiveEnd earliest applicable end, or null when there is none
     * @return true only when an end exists and the submission is strictly after it
     */
    public static boolean isLate(LocalDateTime submittedAt, LocalDateTime effectiveEnd) {
        if (submittedAt == null || effectiveEnd == null) {
            return false;
        }
        return submittedAt.isAfter(effectiveEnd);
    }
}
