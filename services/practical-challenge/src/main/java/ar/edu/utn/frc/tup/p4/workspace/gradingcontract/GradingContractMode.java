package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

/**
 * How the grading contract takes part in the flows that write or publish challenge content. It mirrors the
 * {@code off}, {@code shadow} and {@code on} stages of {@code app.template-validation.mode}, because a contract
 * stricter than the Sandbox must be able to run as an observation before it can reject a save.
 */
@SuppressWarnings("PMD.CommentSize")
public enum GradingContractMode {

    /** The contract is not evaluated at all. */
    OFF,

    /** The contract is evaluated and logged, but it never rejects a save, blocks a publication or rewrites a file. */
    SHADOW,

    /** The contract rejects the save, blocks the publication and keeps the challenge out of the pool. */
    ON
}
