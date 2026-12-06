package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

/**
 * Thrown when the device label is missing or longer than the persisted column.
 */
public class TeacherGitDeviceLabelInvalidException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the single public message.
     */
    public TeacherGitDeviceLabelInvalidException() {
        super("The device label is required and must be at most 255 characters");
    }
}
