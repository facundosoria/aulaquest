package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.UUID;

/**
 * What one student obtained in one challenge of a course, as every grade view reads it.
 *
 * <p>It carries the counted outcome plus the bookkeeping the professor and the student need to
 * explain it: the attempt that counts, the verdict it reached, the retry budget and whether a
 * correction is still pending. The counted score is already the one the configured
 * {@code counted_attempt} rule selects, with retry penalties applied.
 *
 * @param challengeId challenge of the course
 * @param mandatory whether the course marks the challenge as mandatory, or {@code null} when the
 *     caller did not report the course graph and the student never attempted it
 * @param bestScore highest nominal score among the attempts closed with a verdict, or {@code null}
 * @param countedScore score of the attempt that counts, or {@code null} when nothing counts yet
 * @param countedAttemptId attempt that defines the counted score, or {@code null}
 * @param verdict academic verdict of the counted attempt, or {@code null} when there is none
 * @param status progress status of the challenge, already masked when preliminary results are hidden
 * @param attemptsUsed NORMAL attempts consumed
 * @param attemptsLeft NORMAL attempts still available
 * @param pendingCorrection whether an attempt of the challenge awaits correction or manual grading
 * @param late whether the counted attempt was delivered after its deadline
 * @param maxScore top of the score scale of the version the counted attempt pinned; scores are
 *     expressed in this scale
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeGrade(
        UUID challengeId,
        Boolean mandatory,
        BigDecimal bestScore,
        BigDecimal countedScore,
        UUID countedAttemptId,
        AcademicResultStatus verdict,
        ChallengeProgressStatus status,
        int attemptsUsed,
        int attemptsLeft,
        boolean pendingCorrection,
        boolean late,
        int maxScore) {

    /** Lowest accepted attempt counter. */
    private static final int MIN_ATTEMPTS = 0;
    /** Scale of a challenge that does not configure its own maximum. */
    public static final int DEFAULT_MAX_SCORE = 100;
    /** Decimal scale kept while converting a score to a percentage. */
    private static final int PERCENT_SCALE = 4;

    /**
     * Validates the challenge identity, the status, the attempt counters and the score scale.
     */
    public ChallengeGrade {
        Objects.requireNonNull(challengeId, "challengeId is required");
        Objects.requireNonNull(status, "status is required");
        if (attemptsUsed < MIN_ATTEMPTS || attemptsLeft < MIN_ATTEMPTS) {
            throw new IllegalArgumentException("attempt counters cannot be negative");
        }
        if (maxScore <= 0) {
            throw new IllegalArgumentException("maxScore must be positive");
        }
    }

    /**
     * Expresses the counted score as a percentage of the challenge scale, so challenges with
     * different {@code max_score} can be averaged and compared with a 0 to 100 threshold.
     *
     * @return the counted score on a 0 to 100 scale, or {@code null} when nothing counts
     */
    public BigDecimal countedPercentage() {
        return countedScore == null ? null : countedScore
                .multiply(BigDecimal.valueOf(DEFAULT_MAX_SCORE))
                .divide(BigDecimal.valueOf(maxScore), PERCENT_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * Tells whether the student reached the approval threshold of the challenge.
     *
     * @return {@code true} when the challenge is completed
     */
    public boolean passed() {
        return ChallengeProgressStatus.COMPLETED == status;
    }

    /**
     * Tells whether the challenge still admits another attempt or a pending correction.
     *
     * @return {@code true} when the challenge is not resolved yet
     */
    public boolean open() {
        return ChallengeProgressStatus.NOT_STARTED == status || ChallengeProgressStatus.IN_PROGRESS == status;
    }

    /**
     * Tells whether the challenge is marked mandatory, treating an unknown flag as optional.
     *
     * @return {@code true} when the course reported the challenge as mandatory
     */
    public boolean mandatoryChallenge() {
        return Boolean.TRUE.equals(mandatory);
    }
}
