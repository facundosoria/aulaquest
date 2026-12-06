package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol;

/**
 * Shape of one ref update declared by a {@code git-receive-pack} request.
 */
public enum TeacherGitRefKind {

    /** The ref did not exist and is created. */
    CREATE,

    /** The ref moves to another commit, including a force-push. */
    UPDATE,

    /** The ref is deleted. */
    DELETE
}
