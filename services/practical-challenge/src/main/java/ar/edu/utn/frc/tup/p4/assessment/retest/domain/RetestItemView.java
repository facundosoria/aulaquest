package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * An item of a batch together with the outcome of its re-correction row, read in the same query.
 *
 * @param item the item
 * @param regradeStatus the state of its re-correction, or null before it is dispatched
 * @param regradeQuality the grade of its re-correction, or null when it has none
 * @param regradeErrorReason the reason of an ERROR re-correction, or null
 * @param planQuality the grade of an attempt graded by a plan, computed from its criteria, or null
 * @param correctionStatus the state of the correction that gives a first grade, or null
 * @param correctionQuality the quality of that correction, or null
 * @param ai where the reinference of the AI criteria stands, or null when the item has none
 * @param failureDetail the bounded explanation of a failure or a conflict, or null
 * @param attemptOrdinal the ordinal of the attempt among the attempts of its student in the challenge, or null
 * @param submittedAt when the attempt was submitted, or null when the attempt has no submission instant
 */
@SuppressWarnings("PMD.CommentSize")
public record RetestItemView(RetestItem item, RegradeStatus regradeStatus, BigDecimal regradeQuality,
        String regradeErrorReason, BigDecimal planQuality, String correctionStatus,
        BigDecimal correctionQuality, AiReinference ai, String failureDetail, Integer attemptOrdinal,
        Instant submittedAt) {

    /** State of a correction that ended without a grade. */
    private static final String ERROR_STATE = "ERROR";

    /** State of a correction whose copy does not compile. */
    private static final String NO_COMPILE_STATE = "NO_COMPILE";

    /** State of a correction that finished with a grade. */
    private static final String COMPLETED_STATE = "COMPLETED";

    /** Grade a copy that does not compile counts for, as the grade history counts it. */
    private static final BigDecimal NO_COMPILE_GRADE = BigDecimal.ZERO.setScale(2);

    /**
     * The view of an item that has no failure detail yet.
     * @param item the item
     * @param regradeStatus the state of its re-correction
     * @param regradeQuality the grade of its re-correction
     * @param regradeErrorReason the reason of an ERROR re-correction
     * @param planQuality the grade computed from the criteria of its plan
     * @param correctionStatus the state of the correction that gives a first grade
     * @param correctionQuality the quality of that correction
     * @param ai where the reinference of the AI criteria stands
     */
    public RetestItemView(RetestItem item, RegradeStatus regradeStatus, BigDecimal regradeQuality,
            String regradeErrorReason, BigDecimal planQuality, String correctionStatus,
            BigDecimal correctionQuality, AiReinference ai) {
        this(item, regradeStatus, regradeQuality, regradeErrorReason, planQuality, correctionStatus, correctionQuality,
                ai, null, null, null);
    }

    /**
     * The view of an item whose attempt was not read with its ordinal and submission instant.
     * @param item the item
     * @param regradeStatus the state of its re-correction
     * @param regradeQuality the grade of its re-correction
     * @param regradeErrorReason the reason of an ERROR re-correction
     * @param planQuality the grade computed from the criteria of its plan
     * @param correctionStatus the state of the correction that gives a first grade
     * @param correctionQuality the quality of that correction
     * @param ai where the reinference of the AI criteria stands
     * @param failureDetail the bounded explanation of a failure or a conflict
     */
    public RetestItemView(RetestItem item, RegradeStatus regradeStatus, BigDecimal regradeQuality,
            String regradeErrorReason, BigDecimal planQuality, String correctionStatus,
            BigDecimal correctionQuality, AiReinference ai, String failureDetail) {
        this(item, regradeStatus, regradeQuality, regradeErrorReason, planQuality, correctionStatus, correctionQuality,
                ai, failureDetail, null, null);
    }

    /**
     * The grade the retest would give the attempt: the quality of the run, or 0.00 when it does not compile.
     * An item whose AI criteria wait for the professor to authorize the spend has no proposal: the score the
     * AI evaluator would replace is never shown as if it were the new grade.
     * @return the proposed grade, or null while the run has no result or the spend is not authorized
     */
    public BigDecimal proposedQuality() {
        if (ai != null && ai.awaitsAuthorization()) {
            return null;
        }
        if (item.gradingKind() == RetestGradingKind.FIRST) {
            return firstGrade();
        }
        if (item.gradingKind() == RetestGradingKind.PLAN && item.previousQuality() == null) {
            return planQuality;
        }
        if (regradeStatus == RegradeStatus.NO_COMPILE) {
            return NO_COMPILE_GRADE;
        }
        if (regradeStatus != RegradeStatus.COMPLETED) {
            return null;
        }
        return item.gradingKind() == RetestGradingKind.PLAN ? planQuality : regradeQuality;
    }

    /**
     * The same item with the grade computed from the criteria of its plan.
     * @param quality the grade of the plan, or null when it could not be computed
     * @return the item with that grade
     */
    public RetestItemView withPlanQuality(BigDecimal quality) {
        return new RetestItemView(item, regradeStatus, regradeQuality, regradeErrorReason, quality, correctionStatus,
                correctionQuality, ai, failureDetail, attemptOrdinal, submittedAt);
    }

    /**
     * The same item with where its reinference stands.
     * @param reinference the reinference, or null when the item has none
     * @return the item with it
     */
    public RetestItemView withAi(AiReinference reinference) {
        return new RetestItemView(item, regradeStatus, regradeQuality, regradeErrorReason, planQuality,
                correctionStatus, correctionQuality, reinference, failureDetail, attemptOrdinal, submittedAt);
    }

    /**
     * Tells whether the run finished with a grade.
     * @return true when {@link #proposedQuality()} has a value
     */
    public boolean hasProposal() {
        return proposedQuality() != null;
    }

    /**
     * How the grade would move if the retest were applied.
     * @return the movement against the grade the attempt had when the batch was asked
     */
    public RetestChange change() {
        if (item.gradingKind() == RetestGradingKind.FIRST) {
            return hasProposal() ? RetestChange.NEW : RetestChange.UNKNOWN;
        }
        return RetestChange.of(item.previousQuality(), proposedQuality());
    }

    /**
     * Tells whether the ordinary pipeline already gave the attempt its first grade.
     * @return true when the correction finished with a grade
     */
    public boolean isFirstGraded() {
        if (item.gradingKind() == RetestGradingKind.FIRST) {
            return hasProposal();
        }
        return item.gradingKind() == RetestGradingKind.PLAN && item.previousQuality() == null && planQuality != null;
    }

    /**
     * Tells whether the correction that should give the first grade ended without one.
     * @return true when that correction is in error
     */
    public boolean isFirstGradeFailed() {
        if (item.gradingKind() == RetestGradingKind.FIRST) {
            return ERROR_STATE.equals(correctionStatus);
        }
        return item.gradingKind() == RetestGradingKind.PLAN && item.previousQuality() == null
                && ERROR_STATE.equals(correctionStatus) && planQuality == null;
    }

    private BigDecimal firstGrade() {
        if (NO_COMPILE_STATE.equals(correctionStatus)) {
            return NO_COMPILE_GRADE;
        }
        return COMPLETED_STATE.equals(correctionStatus) ? correctionQuality : null;
    }
}
