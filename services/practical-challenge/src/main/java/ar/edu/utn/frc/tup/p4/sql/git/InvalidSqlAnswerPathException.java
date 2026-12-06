package ar.edu.utn.frc.tup.p4.sql.git;

/**
 * The answer path of an SQL challenge breaks the path policy.
 */
public class InvalidSqlAnswerPathException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message what rule the path breaks
     */
    public InvalidSqlAnswerPathException(String message) {
        super(message);
    }
}
