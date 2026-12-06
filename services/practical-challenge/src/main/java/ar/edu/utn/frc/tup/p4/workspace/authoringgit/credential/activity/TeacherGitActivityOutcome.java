package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity;

/**
 * Observed result of a recorded teacher Git action.
 */
public enum TeacherGitActivityOutcome {

    /** The operation completed and the server verified it. */
    SUCCEEDED,

    /** The operation was refused by a policy or by Git itself. */
    REJECTED,

    /** Infrastructure failed or the result could not be verified. */
    FAILED
}
