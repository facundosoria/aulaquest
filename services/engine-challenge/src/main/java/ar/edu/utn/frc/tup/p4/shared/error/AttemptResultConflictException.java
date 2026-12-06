package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/**
 * Indicates that a correction callback cannot be applied to the attempt, either
 * because it is not awaiting correction or because a different result was
 * already registered for it.
 */
public class AttemptResultConflictException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the conflict raised for a callback that does not match the
     * attempt's current state.
     *
     * @param detail human-readable reason logged as an incident
     */
    public AttemptResultConflictException(String detail) {
        super("ATTEMPT_RESULT_CONFLICT", HttpStatus.CONFLICT, detail);
    }
}
