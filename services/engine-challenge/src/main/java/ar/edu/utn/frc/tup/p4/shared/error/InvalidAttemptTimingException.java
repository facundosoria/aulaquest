package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Indicates that an attempt has timestamps that cannot produce a duration. */
public class InvalidAttemptTimingException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /** Creates the invalid timing failure. */
    public InvalidAttemptTimingException() {
        super("INVALID_ATTEMPT_TIMING", HttpStatus.CONFLICT,
                "Attempt delivery time cannot precede its start time");
    }
}
