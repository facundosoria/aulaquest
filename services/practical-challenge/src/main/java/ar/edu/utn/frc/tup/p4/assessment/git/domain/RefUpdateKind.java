package ar.edu.utn.frc.tup.p4.assessment.git.domain;

/**
 * The shape of a ref update observed in a push (GIT-008, GIT-022). It is recorded
 * for information only: a create, a moving update or a deletion are all accepted.
 * Whether an update is a fast-forward or a rewrite cannot be told from the push
 * command alone (the new commit is not on GitHub yet), so an update that is
 * neither a create nor a deletion is reported as {@link #UPDATE}.
 */
public enum RefUpdateKind {

    /** The ref did not exist and is created. */
    CREATE,

    /** The ref moves to another commit. */
    UPDATE,

    /** The ref is deleted. */
    DELETE
}
