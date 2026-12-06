package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ScoreRounding;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Pure score rounding and academic verdict evaluation policies. */
@SuppressWarnings("PMD.CommentSize")
public final class AttemptGradingPolicy {
    /** Fallback approval threshold for historical challenge versions. */
    public static final int DEFAULT_APPROVAL_THRESHOLD = 60;

    private AttemptGradingPolicy() {
    }

    /** Rounds a score using the configured rounding mode (G09-HU40).
     * @param score corrector score, where {@code null} means zero
     * @param rounding configured rounding mode; {@code null} defaults to HALF_UP
     * @return rounded score
     */
    public static BigDecimal roundedScore(BigDecimal score, ScoreRounding rounding) {
        if (score == null) {
            return BigDecimal.ZERO;
        }
        ScoreRounding effective = rounding == null ? ScoreRounding.HALF_UP : rounding;
        return switch (effective) {
            case HALF_UP -> score.setScale(0, RoundingMode.HALF_UP);
            case DOWN -> score.setScale(0, RoundingMode.FLOOR);
            case NONE -> score;
        };
    }

    /** Resolves the approval threshold of a pinned version.
     * @param approvalThreshold threshold from the pinned version, or null for the default (60)
     * @return the threshold the verdict rule uses
     */
    public static int resolvedThreshold(Integer approvalThreshold) {
        return approvalThreshold == null ? DEFAULT_APPROVAL_THRESHOLD : approvalThreshold;
    }

    /** Resolves whether the rounded score meets the minimum passing grade.
     * @param roundedScore score after applying the version's rounding mode
     * @param approvalThreshold threshold from the pinned version, or null for default (60)
     * @return PASSED when the rounded score equals or exceeds the threshold
     */
    public static AcademicResultStatus verdict(BigDecimal roundedScore, Integer approvalThreshold) {
        int threshold = resolvedThreshold(approvalThreshold);
        return roundedScore.compareTo(BigDecimal.valueOf(threshold)) >= 0
                ? AcademicResultStatus.PASSED : AcademicResultStatus.FAILED;
    }
}
