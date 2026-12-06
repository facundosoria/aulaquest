package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

/**
 * Where the reinference of the AI criteria of an attempt graded by a plan stands. It exists only for a batch that
 * asked for {@link RetestLlmPolicy#REINFER_CHANGED} and for an attempt whose sandbox facts changed, which is the
 * only case where the AI evaluator would be shown something different from what it scored the first time.
 *
 * @param state where the reinference stands
 * @param calls how many calls to the AI evaluator it takes: one for each criterion that the AI scored
 */
@SuppressWarnings("PMD.CommentSize")
public record AiReinference(State state, int calls) {

    /** Where the reinference stands. */
    public enum State {

        /** The facts changed and the professor has not authorized the spend yet. */
        AWAITING_AUTHORIZATION,

        /** The spend was authorized and the criteria are being scored. */
        RUNNING,

        /** Every criterion is scored and the grade of the plan can be proposed. */
        READY,

        /** The run could not finish without a professor (no budget, no permission, no input). */
        UNAVAILABLE
    }

    /**
     * Tells whether the attempt waits for the professor to authorize the spend.
     * @return true while the spend is not authorized
     */
    public boolean awaitsAuthorization() {
        return state == State.AWAITING_AUTHORIZATION;
    }
}
