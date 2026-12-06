package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

/**
 * Where an open retest batch stands as a whole, the one word a list of challenges shows for it.
 */
@SuppressWarnings("PMD.CommentSize")
public enum RetestBatchPhase {
    /** Some submission still waits for a runner, a result or the AI evaluator. */
    RUNNING,
    /** Some submission waits for the AI spend to be authorized. */
    AWAITING_AI,
    /** Nothing changes by itself any more: the batch can be confirmed. */
    READY;

    /**
     * Tells the phase of an open batch from its summary.
     * @param summary the counts of the batch
     * @return the phase
     */
    public static RetestBatchPhase of(RetestCounts summary) {
        if (summary.waiting() > 0 || summary.running() > 0) {
            return RUNNING;
        }
        return summary.awaitingAi() > 0 ? AWAITING_AI : READY;
    }

    /**
     * The counts of a batch the phase depends on.
     */
    public interface RetestCounts {
        /**
         * Submissions not handed to a runner yet.
         * @return the count
         */
        int waiting();

        /**
         * Submissions handed to a runner without a result yet.
         * @return the count
         */
        int running();

        /**
         * Submissions waiting for the AI spend to be authorized.
         * @return the count
         */
        int awaitingAi();
    }
}
