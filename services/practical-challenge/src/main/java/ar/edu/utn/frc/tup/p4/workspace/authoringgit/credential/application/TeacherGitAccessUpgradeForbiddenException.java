package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

/**
 * Permissions of an issued credential cannot be increased in place; a new
 * credential must be issued from the challenge.
 */
public class TeacherGitAccessUpgradeForbiddenException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a fixed safe message.
     */
    public TeacherGitAccessUpgradeForbiddenException() {
        super("Increasing the access mode requires issuing a new credential");
    }
}
