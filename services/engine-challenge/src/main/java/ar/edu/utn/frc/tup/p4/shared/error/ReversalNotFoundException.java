package ar.edu.utn.frc.tup.p4.shared.error;

import java.util.UUID;
import org.springframework.http.HttpStatus;

/**
 * Thrown when an attempt reversal cannot be found.
 */
public class ReversalNotFoundException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the attempt identifier.
     *
     * @param attemptId attempt whose reversal was not found
     */
    public ReversalNotFoundException(UUID attemptId) {
        super("REVERSAL_NOT_FOUND", HttpStatus.NOT_FOUND,
                "No reversal found for attempt " + attemptId);
    }
}
