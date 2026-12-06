package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

/**
 * What a retest does with the scores the AI evaluator already gave to an attempt graded by a global plan. It
 * is chosen by the professor for the whole batch and stored with it.
 */
@SuppressWarnings("PMD.CommentSize")
public enum RetestLlmPolicy {

    /** Keep the stored AI scores and recompute only the deterministic criteria. It costs no tokens. */
    KEEP,

    /**
     * Ask the AI evaluator again for the attempts whose execution evidence changed. It is accepted as a value
     * of the contract but not available yet: a batch with plan attempts is refused with it.
     */
    REINFER_CHANGED
}
