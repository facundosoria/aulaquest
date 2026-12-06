package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

/**
 * Validation failure of the teacher Git profile API, answered with a 400 and
 * the snake_case field path of the offending member.
 */
public class TeacherGitProfileValidationException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Snake_case path of the invalid field, or {@code null}. */
    private final String field;

    /**
     * Creates the exception.
     * @param fieldPath snake_case path of the invalid field, or {@code null}
     * @param message safe description
     */
    public TeacherGitProfileValidationException(String fieldPath, String message) {
        super(message);
        this.field = fieldPath;
    }

    /**
     * Creates the exception preserving the original parse or zone failure.
     * @param fieldPath snake_case path of the invalid field, or {@code null}
     * @param message safe description
     * @param cause the rejected value cause, never rendered to the client
     */
    public TeacherGitProfileValidationException(String fieldPath, String message, Throwable cause) {
        super(message, cause);
        this.field = fieldPath;
    }

    /**
     * Returns the invalid field path.
     * @return the snake_case field path, or {@code null}
     */
    public String getField() {
        return field;
    }
}
