package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException;

/**
 * Thrown when a challenge declares a web stack and the dispatch would run it as a console, because neither the
 * component stacks of its frozen composition nor the grading profile its contract declares for that stack can
 * travel. Running a service as a console never starts it and would publish a false zero, so the dispatch is
 * refused before the Sandbox is called.
 *
 * <p>It is final: no retry changes the deployment flags, the publication or the contract. The correction is
 * closed at once as not graded and a teacher decides; once the web chain is enabled, a teacher can requeue it.
 */
@SuppressWarnings("PMD.CommentSize")
public class WebStackNotDispatchableException extends InvalidEvaluationRequestException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the reason the dispatch was refused.
     * @param message what is missing for the challenge to be graded with its stack
     */
    public WebStackNotDispatchableException(String message) {
        super(message);
    }
}
