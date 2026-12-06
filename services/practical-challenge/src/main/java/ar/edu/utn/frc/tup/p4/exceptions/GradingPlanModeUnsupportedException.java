package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * An attempt cannot own a grading plan: its Motor grading mode is not
 * {@code AUTOMATIC}. The refusal is definitive (retrying never helps); the
 * creator fixes it by changing the mode or removing the plan.
 */
public class GradingPlanModeUnsupportedException extends GradingPlanConflictException {
    /** Serialization identity. */
    private static final long serialVersionUID = 1L;

    /** Student-safe explanation, owned by the server. */
    public static final String DETAIL = "A grading plan requires an automatic Motor grading mode: "
            + "this challenge is graded manually or in mixed mode, so its creator must change the "
            + "grading mode to automatic or remove the grading plan before attempts can start";

    /** Creates the refusal with its fixed explanation. */
    public GradingPlanModeUnsupportedException() {
        super(DETAIL);
    }
}
