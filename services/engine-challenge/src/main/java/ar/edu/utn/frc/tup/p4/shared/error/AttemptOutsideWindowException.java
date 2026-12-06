package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** The Roadmap node is not open for a new attempt right now. */
public class AttemptOutsideWindowException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /** Creates the conflict for an attempt opened outside the node availability window. */
    public AttemptOutsideWindowException() {
        // Bare business code: the handler adds the ENGINE_ prefix.
        super("INVALID_ATTEMPT_TIMING", HttpStatus.CONFLICT,
                "The challenge is not open for a new attempt at this moment");
    }
}
