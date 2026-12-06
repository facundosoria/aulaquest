package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Pure late delivery policy decisions for submissions and corrections.
 *
 * <p>Architectural responsibility: evaluates whether a delivery must be accepted,
 * penalized with a percentage reduction, or rejected deterministically, contrasting
 * the submission instant against the effective deadline (timer {@code expires_at} or
 * calendar date {@code due_date}).
 *
 * <p>Linked User Story: G09-HU40 (Attempt Closure Resilience and Consistency).
 */
@SuppressWarnings("PMD.CommentSize")
public final class LateDeliveryPolicy {
    /** Outcome of evaluating a delivery against its deadline. */
    public enum Outcome {
        /** Accepts the delivery, flagging the attempt as late (is_late = true). */
        ACCEPT,
        /** Accepts the delivery applying a percentage reduction to the score. */
        PENALIZE,
        /** Rejects the delivery, leading to FAILED (EXPIRED) closure. */
        REJECT
    }

    /** Percent base of the penalty factor. */
    private static final int PERCENT_BASE = 100;

    private LateDeliveryPolicy() {
    }

    /** Decides how a delivery is treated against the deadline (personal timer or version due date).
     * @param submittedAt recorded submission time, or null
     * @param deadline effective deadline (expiresAt personal timer or version due date), or null
     * @param policy configured late policy, or null
     * @param percent configured penalty percent, or null
     * @return treatment for the delivery
     */
    public static Outcome decide(
            LocalDateTime submittedAt, LocalDateTime deadline, LatePolicy policy, Integer percent) {
        if (submittedAt == null || deadline == null || !submittedAt.isAfter(deadline)) {
            return Outcome.ACCEPT;
        }
        if (policy == LatePolicy.REJECT) {
            return Outcome.REJECT;
        }
        if (policy == LatePolicy.ACCEPT_WITH_PENALTY && percent != null) {
            return Outcome.PENALIZE;
        }
        return Outcome.ACCEPT;
    }

    /** Applies the configured percent reduction to a corrector score.
     * @param score corrector score
     * @param percent configured penalty percent
     * @return reduced score, not rounded
     */
    public static BigDecimal penalizedScore(BigDecimal score, int percent) {
        // Exact: the configured score rounding is applied once, afterwards, by the caller.
        return score.multiply(BigDecimal.valueOf(PERCENT_BASE - percent)).movePointLeft(2);
    }

    /**
     * Determines whether an attempt should receive a late delivery penalty.
     * Evaluates whether the attempt is flagged as late or its submission timestamp exceeds the effective deadline.
     *
     * @param isLate attempt late flag
     * @param submittedAt submission timestamp
     * @param deadline effective deadline
     * @param policy configured late policy
     * @param penaltyPercent configured penalty percent
     * @return true if penalty should be applied
     */
    public static boolean shouldPenalize(
            Boolean isLate, LocalDateTime submittedAt, LocalDateTime deadline,
            LatePolicy policy, Integer penaltyPercent) {
        if (policy != LatePolicy.ACCEPT_WITH_PENALTY || penaltyPercent == null) {
            return false;
        }
        return Boolean.TRUE.equals(isLate)
                || decide(submittedAt, deadline, policy, penaltyPercent) == Outcome.PENALIZE;
    }

    /**
     * Calculates the penalized score according to late policy and penalty percent.
     * If the attempt qualifies for penalty, the score is reduced by the configured percentage.
     * Otherwise, the original score is returned unchanged.
     *
     * @param score raw score
     * @param isLate attempt late flag
     * @param submittedAt submission timestamp
     * @param deadline effective deadline
     * @param policy configured late policy
     * @param penaltyPercent configured penalty percent
     * @return penalized score if applicable, or original score
     */
    public static BigDecimal applyLatePenalty(
            BigDecimal score, Boolean isLate, LocalDateTime submittedAt, LocalDateTime deadline,
            LatePolicy policy, Integer penaltyPercent) {
        if (score == null) {
            return null;
        }
        if (shouldPenalize(isLate, submittedAt, deadline, policy, penaltyPercent)) {
            return penalizedScore(score, penaltyPercent);
        }
        return score;
    }
}
