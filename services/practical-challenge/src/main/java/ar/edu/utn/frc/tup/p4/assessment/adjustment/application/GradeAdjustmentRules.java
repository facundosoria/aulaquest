package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentValidationException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The checks a grade adjustment passes before anything is written.
 *
 * <p>Each rule names its field as it travels on the wire, so the answer's {@code errors[]} points
 * the professor at the value to fix. A grade is a number from 0 to 100 with at most two decimals,
 * written as given: it is never rounded to fit.
 */
@SuppressWarnings("PMD.CommentSize")
final class GradeAdjustmentRules {

    /** Lowest grade accepted. */
    static final BigDecimal MIN_QUALITY = BigDecimal.ZERO;
    /** Highest grade accepted. */
    static final BigDecimal MAX_QUALITY = BigDecimal.valueOf(100);
    /** Most decimal places a grade may carry. */
    static final int MAX_QUALITY_DECIMALS = 2;
    /** Longest reason accepted, in characters, after trimming. */
    static final int MAX_REASON_LENGTH = 2000;
    /**
     * Reason stored and sent to the Motor when the professor gives none. The Motor requires a non-blank
     * reason and compares it on every redelivery of the same event, so it is one fixed text, never built
     * from the time, the language or the professor. It is the text Theoretical (G04) sends for the same
     * case, so the grade history reads the same for both kinds of challenge.
     */
    static final String DEFAULT_REASON = "Ajuste del docente sin motivo indicado";
    /** Wire name of the grade field. */
    static final String QUALITY = "quality";
    /** Wire name of the reason field. */
    static final String REASON = "reason";
    /** Wire name of the cited code review field. */
    static final String CODE_REVIEW_ID = "code_review_id";
    /** Wire name of the minimums waiver field. */
    static final String MINIMUMS_WAIVED = "minimums_waived";
    /** Key of the lower bound in the field parameters. */
    private static final String MIN_KEY = "min";
    /** Key of the upper bound or length limit in the field parameters. */
    private static final String MAX_KEY = "max";

    private GradeAdjustmentRules() {
    }

    /**
     * Checks the grade the professor confirms.
     * @param quality the grade, possibly null
     * @return the rejected fields, empty when the grade is valid
     */
    static List<FieldIssue> qualityIssues(BigDecimal quality) {
        List<FieldIssue> issues = new ArrayList<>();
        if (quality == null) {
            issues.add(new FieldIssue(QUALITY, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
        } else if (quality.compareTo(MIN_QUALITY) < 0 || quality.compareTo(MAX_QUALITY) > 0) {
            issues.add(new FieldIssue(QUALITY, PracticalErrorCode.VALIDATION_OUT_OF_RANGE,
                    Map.of(MIN_KEY, MIN_QUALITY, MAX_KEY, MAX_QUALITY)));
        } else if (quality.stripTrailingZeros().scale() > MAX_QUALITY_DECIMALS) {
            issues.add(new FieldIssue(QUALITY, PracticalErrorCode.VALIDATION_INVALID_FORMAT,
                    Map.of(MAX_KEY, MAX_QUALITY_DECIMALS)));
        }
        return issues;
    }

    /**
     * Trims the reason the professor wrote. The reason is optional: an absent or blank one becomes
     * {@link #DEFAULT_REASON}, also when the professor waives the minimums.
     * @param reason the reason, possibly null
     * @return the trimmed reason, or {@link #DEFAULT_REASON} when absent or blank
     */
    static String reasonText(String reason) {
        return reason == null || reason.isBlank() ? DEFAULT_REASON : reason.strip();
    }

    /**
     * Checks the reason of a grade change.
     * @param reason the reason read by {@link #reasonText}, never null
     * @return the rejected fields, empty when the reason is valid
     */
    static List<FieldIssue> reasonIssues(String reason) {
        List<FieldIssue> issues = new ArrayList<>();
        if (reason.codePointCount(0, reason.length()) > MAX_REASON_LENGTH) {
            issues.add(new FieldIssue(REASON, PracticalErrorCode.VALIDATION_TOO_LONG, Map.of(MAX_KEY, MAX_REASON_LENGTH)));
        }
        return issues;
    }

    /**
     * Checks a waiver of the required minimums. Only an attempt the Motor closed with failed minimums
     * ({@code required_minimums_met = false}) has minimums to waive: without a global plan fact, or with the
     * minimums met, the waiver would mean nothing and is rejected instead of being recorded.
     * @param minimumsWaived whether the professor waives the minimums
     * @param requiredMinimumsMet the announced global plan fact, or null when none was announced
     * @return the rejected fields, empty when the waiver is valid or absent
     */
    static List<FieldIssue> waiverIssues(boolean minimumsWaived, Boolean requiredMinimumsMet) {
        if (minimumsWaived && !Boolean.FALSE.equals(requiredMinimumsMet)) {
            return List.of(new FieldIssue(MINIMUMS_WAIVED, PracticalErrorCode.VALIDATION_INVALID_VALUE, Map.of()));
        }
        return List.of();
    }

    /**
     * Stops the write when any field was rejected.
     * @param issues the rejected fields
     */
    static void ensureValid(List<FieldIssue> issues) {
        if (!issues.isEmpty()) {
            throw new GradeAdjustmentValidationException(issues);
        }
    }
}
