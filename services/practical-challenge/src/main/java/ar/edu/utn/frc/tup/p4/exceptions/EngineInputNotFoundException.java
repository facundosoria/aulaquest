package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when the engine cannot find an input it resolves by id: the
 * tests of a challenge or an evaluation profile.
 */
public class EngineInputNotFoundException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception describing what was not found.
     * @param kind what was being looked up, such as "Evaluation profile"
     * @param id the id that has no match
     */
    public EngineInputNotFoundException(String kind, String id) {
        super(kind + " not found: " + id);
    }

    /**
     * Creates the exception describing what was not found, wrapping the cause.
     * @param kind what was being looked up, such as "Challenge test case"
     * @param id the id that has no match
     * @param cause the failure that made the input unreadable
     */
    public EngineInputNotFoundException(String kind, String id, Throwable cause) {
        super(kind + " not found: " + id, cause);
    }
}
